package com.mnemo.connectors.contacts

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.ContactsConnector
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Concrete Android Contacts Provider connector.
 * Implements direct SQL filtering combined with on-device fuzzy nearest-match ranking
 * (Levenshtein distance, token overlap, prefix matching) to handle exact names, partial queries, and typos.
 */
class AndroidContactsConnector(
    private val context: Context
) : ContactsConnector {

    override suspend fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    override suspend fun searchContacts(query: String): List<MemoryItem> {
        if (!hasPermission() || query.isBlank()) {
            return emptyList()
        }

        val trimmedQuery = query.trim()
        val allContacts = loadAllContacts()

        if (allContacts.isEmpty()) {
            return emptyList()
        }

        // Score and rank all contacts against the query
        val scoredContacts = allContacts.mapNotNull { contact ->
            val score = calculateMatchScore(trimmedQuery, contact)
            if (score > 0.45f) {
                ScoredContact(contact, score)
            } else {
                null
            }
        }.sortedWith(compareByDescending<ScoredContact> { it.score }.thenBy { it.contact.name })

        // Take top 10 best matches
        val topContacts = scoredContacts.take(10).map { it.contact }

        // Populate email addresses for the top contacts
        populateEmailsForContacts(topContacts)

        return topContacts.map { it.toMemoryItem() }
    }

    override suspend fun getContactById(id: String): MemoryItem? {
        if (!hasPermission() || id.isBlank()) return null
        return searchContacts(id).firstOrNull { it.id == "contact_$id" || it.id == id }
    }

    suspend fun getContacts(limit: Int = 100): List<MemoryItem> {
        if (!hasPermission()) return emptyList()
        val contacts = loadAllContacts().take(limit)
        populateEmailsForContacts(contacts)
        return contacts.map { it.toMemoryItem() }
    }

    /**
     * Creates a user-initiated dialer Intent (does not place a call automatically or require CALL_PHONE).
     */
    fun createDialIntent(phoneNumber: String): Intent? {
        val sanitized = phoneNumber.trim()
        if (sanitized.isBlank()) return null
        return Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", sanitized, null)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun loadAllContacts(): List<ContactBuilder> {
        val contactMap = mutableMapOf<String, ContactBuilder>()
        val phoneProjection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL
        )

        try {
            val cursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                phoneProjection,
                null,
                null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )

            cursor?.use {
                val idIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val nameIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)

                var rowCount = 0
                while (it.moveToNext() && rowCount < 800) {
                    rowCount++
                    val id = if (idIdx >= 0) it.getString(idIdx) ?: "" else ""
                    val name = if (nameIdx >= 0) it.getString(nameIdx) ?: "Unknown" else "Unknown"
                    val number = if (numIdx >= 0) it.getString(numIdx) ?: "" else ""
                    val type = if (typeIdx >= 0) it.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
                    val customLabel = if (labelIdx >= 0) it.getString(labelIdx) else null

                    if (id.isNotBlank()) {
                        val builder = contactMap.getOrPut(id) { ContactBuilder(id, name) }
                        if (number.isNotBlank() && !builder.phoneNumbers.contains(number)) {
                            val label = getPhoneTypeLabel(type, customLabel)
                            builder.phoneNumbers.add(if (label.isNotBlank()) "$label: $number" else number)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("ContactsConnector", "Error reading contacts: ${e.message}")
        }

        return contactMap.values.toList()
    }

    private fun populateEmailsForContacts(contacts: List<ContactBuilder>) {
        if (contacts.isEmpty()) return

        val contactMap = contacts.associateBy { it.id }
        val idPlaceholders = contactMap.keys.joinToString(",") { "?" }
        val emailProjection = arrayOf(
            ContactsContract.CommonDataKinds.Email.CONTACT_ID,
            ContactsContract.CommonDataKinds.Email.ADDRESS
        )

        try {
            val emailCursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                emailProjection,
                "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} IN ($idPlaceholders)",
                contactMap.keys.toTypedArray(),
                null
            )

            emailCursor?.use {
                val idIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Email.CONTACT_ID)
                val addrIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)

                while (it.moveToNext()) {
                    val id = if (idIdx >= 0) it.getString(idIdx) ?: "" else ""
                    val address = if (addrIdx >= 0) it.getString(addrIdx) ?: "" else ""
                    if (id.isNotBlank() && address.isNotBlank()) {
                        val builder = contactMap[id]
                        if (builder != null && !builder.emails.contains(address)) {
                            builder.emails.add(address)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // Ignore email query failure
        }
    }

    /**
     * Computes similarity score between 0.0 and 1.0 for contact name and number against user query.
     */
    private fun calculateMatchScore(query: String, contact: ContactBuilder): Float {
        val q = query.lowercase(Locale.ROOT)
        val name = contact.name.lowercase(Locale.ROOT)

        // 1. Exact match
        if (name == q) return 1.0f

        // 2. Direct prefix or suffix match
        if (name.startsWith(q) || name.endsWith(q)) return 0.92f

        // 3. Substring match
        if (name.contains(q)) return 0.85f

        // 4. Token / Word match (e.g. query matches first name or last name)
        val nameTokens = name.split(Regex("""[\s,.-]+"""))
        for (token in nameTokens) {
            if (token == q) return 0.95f
            if (token.startsWith(q)) return 0.88f
            if (token.contains(q) && q.length >= 3) return 0.80f
        }

        // 5. Phone number match
        val cleanQueryDigits = q.filter { it.isDigit() }
        if (cleanQueryDigits.length >= 3) {
            for (phone in contact.phoneNumbers) {
                val digits = phone.filter { it.isDigit() }
                if (digits.contains(cleanQueryDigits)) return 0.90f
            }
        }

        // 6. Fuzzy nearest match via Levenshtein distance on full name and individual tokens
        var bestFuzzyScore = 0.0f
        val fullNameDist = computeLevenshteinDistance(q, name)
        val maxLen = max(q.length, name.length)
        if (maxLen > 0) {
            val similarity = 1.0f - (fullNameDist.toFloat() / maxLen)
            bestFuzzyScore = max(bestFuzzyScore, similarity)
        }

        for (token in nameTokens) {
            if (token.length >= 3) {
                val dist = computeLevenshteinDistance(q, token)
                val tokenMax = max(q.length, token.length)
                val tokenSim = 1.0f - (dist.toFloat() / tokenMax)
                // Boost for 1 or 2 character typos on single words
                if (dist <= 1 && q.length >= 4) {
                    bestFuzzyScore = max(bestFuzzyScore, 0.82f)
                } else if (dist <= 2 && q.length >= 5) {
                    bestFuzzyScore = max(bestFuzzyScore, 0.72f)
                } else {
                    bestFuzzyScore = max(bestFuzzyScore, tokenSim * 0.85f)
                }
            }
        }

        return bestFuzzyScore
    }

    private fun computeLevenshteinDistance(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }

        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j

        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = min(
                    min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                    dp[i - 1][j - 1] + cost
                )
            }
        }
        return dp[s1.length][s2.length]
    }

    private fun getPhoneTypeLabel(type: Int, customLabel: String?): String {
        return when (type) {
            ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "Mobile"
            ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "Home"
            ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "Work"
            ContactsContract.CommonDataKinds.Phone.TYPE_MAIN -> "Main"
            ContactsContract.CommonDataKinds.Phone.TYPE_CUSTOM -> customLabel ?: "Other"
            else -> ""
        }
    }

    private data class ScoredContact(
        val contact: ContactBuilder,
        val score: Float
    )

    private data class ContactBuilder(
        val id: String,
        val name: String,
        val phoneNumbers: MutableList<String> = mutableListOf(),
        val emails: MutableList<String> = mutableListOf()
    ) {
        fun toMemoryItem(): MemoryItem {
            val contentDetails = buildString {
                if (phoneNumbers.isNotEmpty()) {
                    append("Phone: ")
                    append(phoneNumbers.joinToString(", "))
                }
                if (emails.isNotEmpty()) {
                    if (phoneNumbers.isNotEmpty()) append(" | ")
                    append("Email: ")
                    append(emails.joinToString(", "))
                }
                if (phoneNumbers.isEmpty() && emails.isEmpty()) {
                    append("No direct phone or email available")
                }
            }

            return MemoryItem(
                id = "contact_$id",
                sourceType = DataSourceType.CONTACT,
                title = name,
                content = contentDetails,
                personName = name,
                sourceUri = "content://contacts/people/$id"
            )
        }
    }
}
