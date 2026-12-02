package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.EmailAuthState
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.EmailSearchQuery
import com.mnemo.core.model.tool.MnemoTool
import com.mnemo.intelligence.context.RelativeDateParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tool for searching read-only Gmail messages authorized locally via Google OAuth (`gmail.readonly`).
 * Enforces confidential local isolation: emails stay local and are never forwarded to ElevenLabs.
 */
class SearchEmailsTool(
    private val emailConnector: EmailConnector,
    private val dateParser: RelativeDateParser = RelativeDateParser()
) : MnemoTool {
    override val id: String = "tool.email.search"
    override val name: String = "Search Gmail"
    override val description: String = "Searches read-only Gmail messages on-device using local OAuth tokens."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "Sender, subject, or keyword filter", isRequired = false),
        ToolParameter(name = "rawQuery", type = "string", description = "Full natural query", isRequired = false)
    )

    private val dateFmt = SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        val status = emailConnector.getSetupStatus()
        if (!emailConnector.isAvailableInBuild()) {
            return AssistantResult.success(
                message = status.statusDetail,
                sources = emptyList()
            )
        }
        if (!emailConnector.isAuthorized()) {
            val detail = when (status.authState) {
                EmailAuthState.MISSING_OAUTH_CONFIG ->
                    "Gmail OAuth Client ID is not configured yet. Open Settings → Data Sources → Gmail to add your Google OAuth Client ID and sign in."
                EmailAuthState.TOKEN_EXPIRED ->
                    "Gmail authorization expired. Reconnect Gmail in Settings → Data Sources → Gmail."
                else ->
                    "Gmail is not connected yet. Sign in with read-only Gmail access in Settings → Data Sources → Gmail."
            }
            return AssistantResult.failure(
                message = detail,
                error = AssistantError.permissionDenied("gmail.readonly", detail)
            )
        }

        val queryText = (arguments["query"] ?: "").trim()
        val rawQuery = (arguments["rawQuery"] ?: queryText).trim()
        val dateRange = dateParser.extractDateRange(rawQuery)
        val unreadOnly = rawQuery.contains("unread", ignoreCase = true)
        val senderHint = Regex("""\bfrom\s+([A-Za-z0-9._%+-]+(?:@[A-Za-z0-9.-]+)?)""", RegexOption.IGNORE_CASE)
            .find(rawQuery)?.groupValues?.getOrNull(1)

        val searchQuery = EmailSearchQuery(
            text = queryText,
            sender = senderHint,
            startTimeMs = dateRange?.startMs,
            endTimeMs = dateRange?.endMs,
            unreadOnly = unreadOnly,
            maxResults = 15
        )

        val emails = if (queryText.isBlank() && senderHint == null && dateRange == null && !unreadOnly) {
            emailConnector.getRecentEmails(12)
        } else {
            emailConnector.searchEmails(searchQuery)
        }

        if (emails.isEmpty()) {
            val warning = status.statusDetail.substringAfter("Warning:", "").trim()
            val message = if (warning.isNotBlank()) {
                "Could not fetch Gmail messages: $warning"
            } else {
                "No Gmail messages matched \"$rawQuery\"."
            }
            return AssistantResult.success(
                message = message,
                sources = emptyList()
            )
        }

        val items = emails.map { it.toMemoryItem() }
        val sources = items.take(8).map {
            SourceReference(
                sourceType = DataSourceType.EMAIL,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.metadata["snippet"] ?: it.content.take(140)
            )
        }

        val summary = buildString {
            append("Found ${emails.size} email(s)")
            if (status.connectedEmail != null) append(" in ${status.connectedEmail}")
            append(":\n\n")
            emails.take(5).forEachIndexed { idx, mail ->
                append("${idx + 1}. ${mail.subject}\n")
                append("   From: ${mail.senderName.ifBlank { mail.senderEmail }} · ${dateFmt.format(Date(mail.timestampMs))}\n")
                append("   ${mail.snippet.take(140)}\n\n")
            }
        }.trim()

        return AssistantResult.success(
            message = summary,
            sources = sources,
            data = items
        )
    }
}
