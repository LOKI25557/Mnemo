package com.mnemo.app.feature.voice.agent

import com.mnemo.app.feature.voice.provider.PrivacyDecision
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoicePrivacyGateway
import com.mnemo.intelligence.AssistantEngine
import io.elevenlabs.ClientTool
import io.elevenlabs.ClientToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout

/**
 * Official ElevenLabs SDK [ClientTool] implementation for the dashboard tool `ask_mnemo`.
 *
 * Bridges ElevenLabs Conversational AI tool invocations directly to Mnemo's existing
 * local [AssistantEngine], enforcing input validation, timeout protection, and privacy filtering
 * before returning grounded answers to the conversational agent.
 */
class MnemoClientTool(
    private val assistantEngine: AssistantEngine,
    private val consentManager: VoiceConsentManager,
    private val privacyGateway: VoicePrivacyGateway = VoicePrivacyGateway(),
    private val onToolExecuted: (query: String, responseSummary: String, isError: Boolean) -> Unit = { _, _, _ -> }
) : ClientTool {

    override suspend fun execute(parameters: Map<String, Any>): ClientToolResult {
        val rawQuery = (parameters[PARAM_QUERY] as? String)?.trim()
            ?: (parameters["text"] as? String)?.trim()
            ?: ""

        if (rawQuery.isBlank()) {
            val msg = "The 'query' parameter is required and cannot be blank."
            onToolExecuted("", msg, true)
            return ClientToolResult.failure(msg)
        }

        if (rawQuery.length > MAX_QUERY_LENGTH) {
            val msg = "Query exceeds maximum allowed length of $MAX_QUERY_LENGTH characters."
            onToolExecuted(rawQuery.take(80), msg, true)
            return ClientToolResult.failure(msg)
        }

        return try {
            val result = withTimeout(TOOL_EXECUTION_TIMEOUT_MS) {
                assistantEngine.processQuery(rawQuery)
            }

            val responseText = buildString {
                append(result.message.trim())
                if (result.sources.isNotEmpty()) {
                    val sourceTitles = result.sources.take(3).joinToString(", ") {
                        "${it.sourceType.name.lowercase()}: ${it.title}"
                    }
                    append("\n[Sources: $sourceTitles]")
                }
            }.trim()

            if (!result.isSuccess && result.error?.code == "PERMISSION_DENIED") {
                val msg = result.message.ifBlank {
                    "Permission required on device to answer this request."
                }
                onToolExecuted(rawQuery, msg, true)
                return ClientToolResult.success(msg)
            }

            // Enforce privacy policy before returning personal memory content to cloud agent
            val allowSensitive = consentManager.state.value.allowSensitiveCloudSpeech
            val privacyDecision = privacyGateway.evaluateTextSensitivity(
                text = responseText,
                allowSensitivePersonalData = allowSensitive
            )

            when (privacyDecision) {
                is PrivacyDecision.Allowed -> {
                    consentManager.recordCloudActivity("ASK_MNEMO", "SUCCESS", privacyDecision.sanitizedText.length)
                    onToolExecuted(rawQuery, privacyDecision.sanitizedText, false)
                    ClientToolResult.success(privacyDecision.sanitizedText)
                }
                is PrivacyDecision.Blocked -> {
                    val safeNote = "I found matching private details locally on your device, " +
                        "but Mnemo's privacy shield blocked sharing sensitive data over the cloud (${privacyDecision.reason}). " +
                        "Please view the answer directly inside Mnemo."
                    consentManager.recordCloudActivity("ASK_MNEMO", "PRIVACY_REDACTED", 0)
                    onToolExecuted(rawQuery, safeNote, false)
                    ClientToolResult.success(safeNote)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            val errorMsg = "Unable to process Mnemo query: ${e.message ?: "internal error"}"
            onToolExecuted(rawQuery, errorMsg, true)
            ClientToolResult.failure(errorMsg)
        }
    }

    companion object {
        const val TOOL_NAME = "ask_mnemo"
        const val PARAM_QUERY = "query"
        const val MAX_QUERY_LENGTH = 500
        const val TOOL_EXECUTION_TIMEOUT_MS = 12_000L
    }
}
