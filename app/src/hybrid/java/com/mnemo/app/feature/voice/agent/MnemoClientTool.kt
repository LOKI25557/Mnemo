package com.mnemo.app.feature.voice.agent

import com.mnemo.app.feature.voice.provider.PrivacyDecision
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoicePrivacyGateway
import com.mnemo.core.model.AssistantResult
import com.mnemo.intelligence.AssistantEngine
import io.elevenlabs.ClientTool
import io.elevenlabs.ClientToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout

/**
 * Official ElevenLabs SDK [ClientTool] implementation for the dashboard tool `ask_mnemo`.
 *
 * Bridges ElevenLabs Conversational AI queries to Mnemo's local [AssistantEngine],
 * strictly blocking personal/confidential vault/contact/email/message/calendar payloads
 * from leaving the device and handing private results off to local UI + offline TTS instead.
 */
class MnemoClientTool(
    private val assistantEngine: AssistantEngine,
    private val consentManager: VoiceConsentManager,
    private val privacyGateway: VoicePrivacyGateway = VoicePrivacyGateway(),
    private val onToolExecuted: (query: String, responseSummary: String, isError: Boolean) -> Unit = { _, _, _ -> },
    private val onPrivateLocalHandoff: (query: String, localResult: AssistantResult) -> Unit = { _, _ -> }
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

            if (!result.isSuccess && result.error?.code == "PERMISSION_DENIED") {
                val msg = result.message.ifBlank {
                    "Device permission is required inside Mnemo to answer this request."
                }
                onToolExecuted(rawQuery, msg, true)
                return ClientToolResult.success(msg)
            }

            // Enforce strict on-device isolation: NEVER transmit private/confidential data to ElevenLabs
            val cloudCheck = privacyGateway.evaluateAssistantResultForCloud(result)

            when (cloudCheck) {
                is PrivacyDecision.Allowed -> {
                    val responseText = buildString {
                        append(cloudCheck.sanitizedText)
                        if (result.sources.isNotEmpty()) {
                            val sourceTitles = result.sources.take(3).joinToString(", ") {
                                "${it.sourceType.name.lowercase()}: ${it.title}"
                            }
                            append("\n[Sources: $sourceTitles]")
                        }
                    }.trim()
                    consentManager.recordCloudActivity("ASK_MNEMO", "SUCCESS", responseText.length)
                    onToolExecuted(rawQuery, responseText, false)
                    ClientToolResult.success(responseText)
                }
                is PrivacyDecision.Blocked -> {
                    onPrivateLocalHandoff(rawQuery, result)
                    val safeNote = "I resolved that personal request locally on the user's phone, " +
                        "and displayed the private result inside Mnemo on-device without transmitting personal data."
                    consentManager.recordCloudActivity("ASK_MNEMO", "LOCAL_PRIVATE_HANDOFF", 0)
                    onToolExecuted(rawQuery, "Handled locally (${cloudCheck.reason})", false)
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
        const val TOOL_EXECUTION_TIMEOUT_MS = 10_000L
    }
}
