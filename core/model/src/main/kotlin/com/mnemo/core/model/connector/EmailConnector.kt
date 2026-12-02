package com.mnemo.core.model.connector

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.privacy.SensitivityLevel

enum class EmailAuthState {
    DISCONNECTED,
    MISSING_OAUTH_CONFIG,
    AWAITING_AUTHORIZATION,
    CONNECTED,
    TOKEN_EXPIRED,
    ERROR
}

data class GmailSetupStatus(
    val authState: EmailAuthState = EmailAuthState.DISCONNECTED,
    val connectedEmail: String? = null,
    val hasClientIdConfigured: Boolean = false,
    val statusDetail: String = "Gmail OAuth Client ID not configured."
)

data class EmailSearchQuery(
    val text: String = "",
    val sender: String? = null,
    val startTimeMs: Long? = null,
    val endTimeMs: Long? = null,
    val unreadOnly: Boolean = false,
    val maxResults: Int = 20
)

data class EmailMessageRecord(
    val id: String,
    val threadId: String,
    val subject: String,
    val senderName: String,
    val senderEmail: String,
    val snippet: String,
    val bodyPlainText: String,
    val timestampMs: Long,
    val isUnread: Boolean = false,
    val labels: List<String> = emptyList(),
    val sensitivityLevel: SensitivityLevel = SensitivityLevel.CONFIDENTIAL
) {
    fun toMemoryItem(): MemoryItem = MemoryItem(
        id = "gmail_$id",
        sourceType = DataSourceType.EMAIL,
        title = subject.ifBlank { "(No Subject)" },
        content = bodyPlainText.ifBlank { snippet },
        personName = senderName.ifBlank { senderEmail },
        timestamp = timestampMs,
        sourceUri = "https://mail.google.com/mail/u/0/#all/$id",
        metadata = buildMap {
            put("messageId", id)
            put("threadId", threadId)
            put("senderEmail", senderEmail)
            put("senderName", senderName)
            put("sender", senderName.ifBlank { senderEmail })
            put("snippet", snippet.take(240))
            put("body_excerpt", bodyPlainText.take(1500))
            put("unread", isUnread.toString())
            put("sensitivity_level", sensitivityLevel.name)
            put("origin", "gmail")
        }
    )
}

/**
 * Read-only Gmail OAuth + REST connector interface (`gmail.readonly` scope).
 * Confidential email payloads must stay local on device and must NEVER be sent to ElevenLabs.
 */
interface EmailConnector {
    suspend fun getSetupStatus(): GmailSetupStatus
    suspend fun isAuthorized(): Boolean
    suspend fun searchEmails(query: EmailSearchQuery): List<EmailMessageRecord>
    suspend fun getRecentEmails(limit: Int = 15): List<EmailMessageRecord>
    suspend fun fetchFullEmail(messageId: String): EmailMessageRecord?
    suspend fun disconnect(): Boolean
    fun isAvailableInBuild(): Boolean = false
}

/**
 * Strictly offline fallback used in the `offline` flavor (zero INTERNET permission).
 */
class OfflineUnavailableEmailConnector : EmailConnector {
    override suspend fun getSetupStatus(): GmailSetupStatus = GmailSetupStatus(
        authState = EmailAuthState.MISSING_OAUTH_CONFIG,
        hasClientIdConfigured = false,
        statusDetail = "Gmail integration is disabled in the 100% Offline build (zero network permission). Switch to Hybrid build to authorize read-only Gmail."
    )

    override suspend fun isAuthorized(): Boolean = false
    override suspend fun searchEmails(query: EmailSearchQuery): List<EmailMessageRecord> = emptyList()
    override suspend fun getRecentEmails(limit: Int): List<EmailMessageRecord> = emptyList()
    override suspend fun fetchFullEmail(messageId: String): EmailMessageRecord? = null
    override suspend fun disconnect(): Boolean = true
    override fun isAvailableInBuild(): Boolean = false
}
