package com.mnemo.app.feature.gmail

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import com.mnemo.core.model.connector.EmailAuthState
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.EmailMessageRecord
import com.mnemo.core.model.connector.EmailSearchQuery
import com.mnemo.core.model.connector.GmailSetupStatus
import com.mnemo.core.model.privacy.SensitivityLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Read-only Gmail REST API v1 connector (`gmail.readonly`).
 * Sanitizes HTML content safely (no remote tracking/auto-download) and marks all
 * email payloads strictly [SensitivityLevel.CONFIDENTIAL].
 */
class AndroidGmailConnector(
    private val context: Context,
    val oauthManager: GmailOAuthManager
) : EmailConnector {

    private val messageCache = LruCache<String, EmailMessageRecord>(60)

    @Volatile
    private var lastApiError: String? = null

    override fun isAvailableInBuild(): Boolean = true

    override suspend fun getSetupStatus(): GmailSetupStatus {
        val base = oauthManager.refreshStatusState()
        val apiErr = lastApiError
        return if (!apiErr.isNullOrBlank() && base.authState == EmailAuthState.CONNECTED) {
            base.copy(statusDetail = "${base.statusDetail} · Warning: $apiErr")
        } else {
            base
        }
    }

    override suspend fun isAuthorized(): Boolean = oauthManager.getValidAccessToken() != null

    override suspend fun disconnect(): Boolean {
        messageCache.evictAll()
        return oauthManager.disconnect()
    }

    override suspend fun getRecentEmails(limit: Int): List<EmailMessageRecord> =
        searchEmails(EmailSearchQuery(maxResults = limit))

    override suspend fun searchEmails(query: EmailSearchQuery): List<EmailMessageRecord> =
        withContext(Dispatchers.IO) {
            lastApiError = null
            var token = oauthManager.getValidAccessToken() ?: return@withContext emptyList()
            val qString = buildGmailSearchQuery(query)
            val encodedQ = URLEncoder.encode(qString, "UTF-8")
            val url = "$GMAIL_BASE/messages?maxResults=${query.maxResults.coerceIn(1, 25)}" +
                if (qString.isNotBlank()) "&q=$encodedQ" else ""

            var listJson = getJson(url, token)
            if (listJson == null && lastApiError?.contains("401") == true) {
                val refreshed = oauthManager.forceRefreshAccessToken()
                if (refreshed != null) {
                    token = refreshed
                    lastApiError = null
                    listJson = getJson(url, token)
                }
            }
            val resolvedList = listJson ?: return@withContext emptyList()
            val messagesArray = resolvedList.optJSONArray("messages") ?: return@withContext emptyList()

            val results = mutableListOf<EmailMessageRecord>()
            for (i in 0 until messagesArray.length()) {
                val id = messagesArray.optJSONObject(i)?.optString("id", "").orEmpty()
                if (id.isBlank()) continue
                val cached = messageCache.get(id)
                val record = cached ?: fetchFullEmailWithToken(id, token)?.also { messageCache.put(id, it) }
                if (record != null) results += record
            }
            results.sortedByDescending { it.timestampMs }
        }

    override suspend fun fetchFullEmail(messageId: String): EmailMessageRecord? =
        withContext(Dispatchers.IO) {
            messageCache.get(messageId)?.let { return@withContext it }
            val token = oauthManager.getValidAccessToken() ?: return@withContext null
            fetchFullEmailWithToken(messageId, token)?.also { messageCache.put(messageId, it) }
        }

    fun openInGmailApp(messageUrl: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(messageUrl)).apply {
                setPackage("com.google.android.gm")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(messageUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun fetchFullEmailWithToken(id: String, token: String): EmailMessageRecord? {
        val json = getJson("$GMAIL_BASE/messages/$id?format=full", token) ?: return null
        val threadId = json.optString("threadId", "")
        val snippet = json.optString("snippet", "")
        val internalDate = json.optLong("internalDate", System.currentTimeMillis())
        val labelArray = json.optJSONArray("labelIds") ?: JSONArray()
        val labels = (0 until labelArray.length()).mapNotNull { labelArray.optString(it, null) }

        val payload = json.optJSONObject("payload")
        val headers = payload?.optJSONArray("headers") ?: JSONArray()
        var subject = ""
        var fromRaw = ""
        for (i in 0 until headers.length()) {
            val h = headers.optJSONObject(i) ?: continue
            when (h.optString("name", "").lowercase()) {
                "subject" -> subject = h.optString("value", "")
                "from" -> fromRaw = h.optString("value", "")
            }
        }
        val (senderName, senderEmail) = parseSender(fromRaw)
        val plainBody = extractBodyText(payload).ifBlank { snippet }

        return EmailMessageRecord(
            id = id,
            threadId = threadId,
            subject = subject,
            senderName = senderName,
            senderEmail = senderEmail,
            snippet = snippet,
            bodyPlainText = plainBody,
            timestampMs = internalDate,
            isUnread = labels.contains("UNREAD"),
            labels = labels,
            sensitivityLevel = SensitivityLevel.CONFIDENTIAL
        )
    }

    private fun extractBodyText(payload: JSONObject?): String {
        if (payload == null) return ""
        val mime = payload.optString("mimeType", "").lowercase()
        val bodyData = payload.optJSONObject("body")?.optString("data", "").orEmpty()
        if (bodyData.isNotBlank()) {
            val decoded = decodeBase64Url(bodyData)
            if (mime == "text/plain") return decoded
            if (mime == "text/html") return stripUnsafeHtml(decoded)
        }
        val parts = payload.optJSONArray("parts") ?: return ""
        var htmlFallback = ""
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            val partMime = part.optString("mimeType", "").lowercase()
            val text = extractBodyText(part)
            if (partMime == "text/plain" && text.isNotBlank()) return text
            if (htmlFallback.isBlank() && text.isNotBlank()) htmlFallback = text
        }
        return htmlFallback
    }

    private fun decodeBase64Url(encoded: String): String {
        return try {
            val bytes = Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP)
            String(bytes, Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private fun stripUnsafeHtml(html: String): String {
        return html
            .replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</tr>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun parseSender(fromRaw: String): Pair<String, String> {
        val emailMatch = Regex("<([^>]+)>").find(fromRaw)
        val email = emailMatch?.groupValues?.getOrNull(1)?.trim() ?: fromRaw.trim()
        val name = fromRaw.substringBefore("<").trim().trim('"').ifBlank { email }
        return name to email
    }

    private fun buildGmailSearchQuery(query: EmailSearchQuery): String = buildList {
        if (!query.sender.isNullOrBlank()) add("from:${query.sender}")
        if (query.unreadOnly) add("is:unread")
        query.startTimeMs?.let { add("after:${it / 1000L}") }
        query.endTimeMs?.let { add("before:${(it / 1000L) + 1}") }
        if (query.text.isNotBlank()) add(query.text)
    }.joinToString(" ").trim()

    private fun getJson(urlString: String, token: String): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $token")
                connectTimeout = 10_000
                readTimeout = 12_000
            }
            val code = conn.responseCode
            if (code in 200..299) {
                lastApiError = null
                JSONObject(conn.inputStream.bufferedReader().readText())
            } else {
                val errBody = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val errMsg = runCatching {
                    JSONObject(errBody).optJSONObject("error")?.optString("message")
                }.getOrNull()?.takeIf { it.isNotBlank() }
                lastApiError = "Gmail API HTTP $code${errMsg?.let { ": $it" } ?: ""}"
                null
            }
        } catch (e: Exception) {
            lastApiError = "Gmail request error: ${e.message ?: "network error"}"
            null
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val GMAIL_BASE = "https://gmail.googleapis.com/gmail/v1/users/me"
    }
}
