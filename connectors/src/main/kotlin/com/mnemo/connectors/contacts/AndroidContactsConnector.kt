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
import com.mnemo.core.model.vault.RelationshipMappingRepository
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Concrete Android Contacts Provider connector.
 * Implements direct SQL filtering combined with on-device fuzzy nearest-match ranking
 * (Levenshtein distance, token overlap, prefix matching) to handle exact names, partial queries, and typos.
 */
class AndroidContactsConnector(
    private val context: Context,
    private val relationshipRepository: RelationshipMappingRepository? = null
) : ContactsConnector {

    override suspend fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun hasCallPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Safely opens the pre-filled native Android phone dialer via [Intent.ACTION_DIAL].
     * Never silently initiates a blind phone call without explicit user confirmation on the dialer.
     */
    override suspend fun placeCall(phoneNumber: String): Boolean {
        val sanitized = phoneNumber.filter { it.isDigit() || it == '+' }.trim()
        if (sanitized.isBlank()) return false
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", sanitized, null)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(dialIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun searchContacts(query: String): List<MemoryItem> {
        if (!hasPermission() || query.isBlank()) {
            return emptyList()
        }

        val trimmedQuery = query.trim()
        val confirmedMapping = try {
            val tokens = ContactNameMatcher.extractMeaningfulTokens(trimmedQuery)
            val primaryAlias = tokens.joinToString(" ").ifBlank { trimmedQuery }
            relationshipRepository?.findByAlias(primaryAlias)
                ?: relationshipRepository?.findByAlias(trimmedQuery)
        } catch (_: Exception) {
            null
        }

        val allContacts = loadAllContacts()
        if (allContacts.isEmpty()) {
            return emptyList()
        }
        populateNicknamesForContacts(allContacts)

        val scoredContacts = allContacts.mapNotNull { contact ->
            var score = calculateMatchScore(trimmedQuery, contact)
            if (confirmedMapping != null &&
                (contact.id == confirmedMapping.contactId ||
                    contact.name.equals(confirmedMapping.contactName, ignoreCase = true))
            ) {
                score = maxOf(score, 0.99f)
            }
            if (score > 0.36f) {
                ScoredContact(contact, score)
            } else {
                null
            }
        }.sortedWith(compareByDescending<ScoredContact> { it.score }.thenBy { it.contact.name })

        val topScored = scoredContacts.take(15)
        val topContacts = topScored.map { it.contact }
        populateEmailsForContacts(topContacts)
        return topScored.map { scored -> scored.contact.toMemoryItem(scored.score) }
    }

    override suspend fun getContactById(id: String): MemoryItem? {
        if (!hasPermission() || id.isBlank()) return null
        return searchContacts(id).firstOrNull { it.id == "contact_$id" || it.id == id }
    }

    override suspend fun listAllContacts(limit: Int): List<MemoryItem> = getContacts(limit)

    suspend fun getContacts(limit: Int = 100): List<MemoryItem> {
        if (!hasPermission()) return emptyList()
        val contacts = loadAllContacts().take(limit)
        populateNicknamesForContacts(contacts)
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
                while (it.moveToNext() && rowCount < 5000) {
                    rowCount++
                    val id = if (idIdx >= 0) it.getString(idIdx) ?: "" else ""
                    val name = if (nameIdx >= 0) it.getString(nameIdx) ?: "Unknown" else "Unknown"
                    val number = if (numIdx >= 0) it.getString(numIdx) ?: "" else ""
                    val type = if (typeIdx >= 0) it.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
                    val customLabel = if (labelIdx >= 0) it.getString(labelIdx) else null

                    if (id.isNotBlank()) {
                        val builder = contactMap.getOrPut(id) { ContactBuilder(id, name) }
                        if (number.isNotBlank() && !builder.rawNumbers.contains(number)) {
                            builder.rawNumbers.add(number)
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

    private fun calculateMatchScore(query: String, contact: ContactBuilder): Float {
        var best = ContactNameMatcher.score(query, contact.name, contact.phoneNumbers)
        for (nick in contact.nicknames) {
            val nickScore = ContactNameMatcher.score(query, nick, contact.phoneNumbers)
            if (nickScore > best) best = nickScore
        }
        return best
    }

    private fun populateNicknamesForContacts(contacts: List<ContactBuilder>) {
        if (contacts.isEmpty()) return
        val byId = contacts.associateBy { it.id }
        val projection = arrayOf(
            ContactsContract.Data.CONTACT_ID,
            ContactsContract.CommonDataKinds.Nickname.NAME
        )
        val selection = "${ContactsContract.Data.MIMETYPE} = ?"
        val selectionArgs = arrayOf(ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE)
        try {
            val cursor = context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )
            cursor?.use {
                val idIdx = it.getColumnIndex(ContactsContract.Data.CONTACT_ID)
                val nickIdx = it.getColumnIndex(ContactsContract.CommonDataKinds.Nickname.NAME)
                while (it.moveToNext()) {
                    val cid = if (idIdx >= 0) it.getString(idIdx) ?: "" else ""
                    val nick = if (nickIdx >= 0) it.getString(nickIdx)?.trim() ?: "" else ""
                    if (cid.isNotBlank() && nick.isNotBlank()) {
                        val builder = byId[cid]
                        if (builder != null && !builder.nicknames.contains(nick)) {
                            builder.nicknames.add(nick)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Nickname lookup is best-effort
        }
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
        val rawNumbers: MutableList<String> = mutableListOf(),
        val emails: MutableList<String> = mutableListOf(),
        val nicknames: MutableList<String> = mutableListOf()
    ) {
        fun toMemoryItem(matchScore: Float? = null): MemoryItem {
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
                sourceUri = "content://contacts/people/$id",
                metadata = buildMap {
                    rawNumbers.firstOrNull()?.let {
                        put("primaryPhone", it)
                        put("primary_phone", it)
                    }
                    if (rawNumbers.isNotEmpty()) {
                        put("phoneCount", rawNumbers.size.toString())
                        put("allPhones", rawNumbers.joinToString("|"))
                        put("allLabeledPhones", phoneNumbers.joinToString(" | "))
                    }
                    if (emails.isNotEmpty()) {
                        put("primaryEmail", emails.first())
                    }
                    if (nicknames.isNotEmpty()) {
                        put("nicknames", nicknames.joinToString("|"))
                    }
                    if (matchScore != null) {
                        put("matchScore", String.format(Locale.US, "%.3f", matchScore))
                    }
                    put("contactId", id)
                }
            )
        }
    }
}
