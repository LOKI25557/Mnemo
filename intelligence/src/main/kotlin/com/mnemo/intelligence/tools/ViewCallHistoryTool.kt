package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.CallLogConnector
import com.mnemo.core.model.tool.MnemoTool

/**
 * Tool for inspecting local call history, missed calls, and last call timestamps.
 * Operates strictly on-device using local Android CallLog ContentProvider.
 * Assigned to Mnemo Intelligence & Connectors.
 */
class ViewCallHistoryTool(
    private val callLogConnector: CallLogConnector? = null
) : MnemoTool {
    override val id: String = "tool.calls.history"
    override val name: String = "Call History"
    override val description: String = "Retrieves recent call history, missed calls, and contact call records from the device."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "Contact name or phone number", isRequired = false),
        ToolParameter(name = "type", type = "string", description = "Call filter: all, missed, outgoing, incoming", isRequired = false)
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        if (callLogConnector == null) {
            return AssistantResult.failure(
                message = "Call log connector is not currently registered on this device.",
                error = AssistantError.notFound("connector", "CallLogConnector")
            )
        }

        if (!callLogConnector.hasPermission()) {
            return AssistantResult.failure(
                message = "Call log permission (READ_CALL_LOG) has not been granted. Please enable it in Settings to view call history.",
                error = AssistantError.permissionDenied("android.permission.READ_CALL_LOG", "Missing call log permission")
            )
        }

        val contactQuery = (arguments["query"] ?: arguments["name"])?.trim() ?: ""
        val filterType = arguments["type"]?.trim()?.lowercase() ?: "all"

        val records = when {
            filterType == "missed" -> callLogConnector.getMissedCalls(10)
            contactQuery.isNotBlank() -> callLogConnector.getCallsForContact(contactQuery, 10)
            else -> callLogConnector.getRecentCalls(15)
        }

        if (records.isEmpty()) {
            val label = if (contactQuery.isNotBlank()) "with '$contactQuery'" else "in call history"
            return AssistantResult.success(
                message = "No call records found $label.",
                sources = emptyList()
            )
        }

        val sources = records.take(10).map {
            SourceReference(
                sourceType = DataSourceType.CALL_LOG,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.content
            )
        }

        val summary = buildString {
            if (contactQuery.isNotBlank()) {
                append("Call history for $contactQuery:\n\n")
            } else if (filterType == "missed") {
                append("Recent missed calls:\n\n")
            } else {
                append("Recent call history:\n\n")
            }
            records.take(5).forEachIndexed { index, record ->
                append("${index + 1}. ${record.title} — ${record.content}\n")
            }
        }.trim()

        return AssistantResult.success(
            message = summary,
            sources = sources,
            data = records
        )
    }
}
