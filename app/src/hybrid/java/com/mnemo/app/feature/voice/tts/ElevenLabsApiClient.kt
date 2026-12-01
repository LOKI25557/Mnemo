package com.mnemo.app.feature.voice.tts

import com.mnemo.app.feature.voice.provider.ElevenLabsConfig
import com.mnemo.app.feature.voice.provider.ElevenLabsError
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * HTTP client for ElevenLabs TTS and private conversation token retrieval.
 *
 * Security model:
 * - Never embeds or logs API keys or Bearer tokens.
 * - Prefers Mnemo's authenticated FastAPI backend proxy when configured.
 * - Supports user-entered encrypted direct key only when explicitly provided in settings.
 */
class ElevenLabsApiClient(
    private val consentManager: VoiceConsentManager
) {
    suspend fun synthesizeSpeech(
        text: String,
        voiceId: String = consentManager.state.value.selectedVoiceId,
        speed: Float = consentManager.state.value.speechSpeed,
        modelId: String = ElevenLabsConfig.DEFAULT_TTS_MODEL_ID
    ): ByteArray = withContext(Dispatchers.IO) {
        val prefs = consentManager.state.value
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "TTS text must not be blank" }

        val proxyUrl = prefs.proxyBaseUrl.trim().trimEnd('/')
        val proxyToken = consentManager.getProxyAuthToken()
        val directKey = consentManager.getDirectApiKey()

        val useProxy = proxyUrl.isNotBlank() && proxyToken.isNotBlank()
        if (!useProxy && directKey.isBlank()) {
            throw ElevenLabsError.InvalidCredentials(
                "No ElevenLabs backend proxy or user API key configured in Voice Settings."
            )
        }

        val payload = JSONObject().apply {
            put("text", cleanText)
            put("model_id", modelId)
            put("voice_id", voiceId)
            put("output_format", ElevenLabsConfig.DEFAULT_OUTPUT_FORMAT)
            put("speed", speed.toDouble())
        }

        if (useProxy) {
            try {
                return@withContext executeBytesPost(
                    endpointUrl = "$proxyUrl/v1/tts",
                    jsonBody = payload.toString(),
                    authHeaderName = "Authorization",
                    authHeaderValue = "Bearer $proxyToken"
                )
            } catch (proxyErr: Exception) {
                if (directKey.isBlank()) throw proxyErr
            }
        }

        val directPayload = JSONObject().apply {
            put("text", cleanText)
            put("model_id", modelId)
            put(
                "voice_settings",
                JSONObject().apply {
                    put("stability", 0.5)
                    put("similarity_boost", 0.75)
                    put("speed", speed.toDouble())
                }
            )
        }

        executeBytesPost(
            endpointUrl = "${ElevenLabsConfig.DIRECT_API_BASE_URL}/v1/text-to-speech/$voiceId?output_format=${ElevenLabsConfig.DEFAULT_OUTPUT_FORMAT}&optimize_streaming_latency=3",
            jsonBody = directPayload.toString(),
            authHeaderName = "xi-api-key",
            authHeaderValue = directKey
        )
    }

    /**
     * Fetches a short-lived WebRTC conversation token from Mnemo's authenticated backend proxy,
     * falling back cleanly to ElevenLabs' direct conversation-token endpoint using [directKey].
     */
    suspend fun fetchConversationToken(agentId: String): String = withContext(Dispatchers.IO) {
        val prefs = consentManager.state.value
        val proxyUrl = prefs.proxyBaseUrl.trim().trimEnd('/')
        val proxyToken = consentManager.getProxyAuthToken()
        val directKey = consentManager.getDirectApiKey()

        if (proxyUrl.isNotBlank() && proxyToken.isNotBlank()) {
            try {
                val payload = JSONObject().apply {
                    put("agent_id", agentId)
                }
                val bytes = executeBytesPost(
                    endpointUrl = "$proxyUrl/v1/convai/conversation-token",
                    jsonBody = payload.toString(),
                    authHeaderName = "Authorization",
                    authHeaderValue = "Bearer $proxyToken",
                    acceptHeader = "application/json"
                )
                val token = JSONObject(bytes.toString(Charsets.UTF_8)).optString("token", "").trim()
                if (token.isNotBlank()) return@withContext token
            } catch (proxyErr: Exception) {
                if (directKey.isBlank()) throw proxyErr
            }
        }

        if (directKey.isBlank()) {
            throw ElevenLabsError.InvalidCredentials(
                "Private agent token requires either a running FastAPI proxy or an ElevenLabs API key."
            )
        }

        val encodedId = java.net.URLEncoder.encode(agentId, "UTF-8")
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("${ElevenLabsConfig.DIRECT_API_BASE_URL}/v1/convai/conversation/token?agent_id=$encodedId").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = ElevenLabsConfig.CONNECT_TIMEOUT_MS
                readTimeout = ElevenLabsConfig.READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                setRequestProperty("xi-api-key", directKey)
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val token = JSONObject(body).optString("token", "").trim()
                if (token.isNotBlank()) return@withContext token
                throw ElevenLabsError.HttpFailure(502, "ElevenLabs response missing conversation token.")
            }
            throw when (code) {
                401, 403 -> ElevenLabsError.InvalidCredentials("ElevenLabs token rejected (HTTP $code).")
                else -> ElevenLabsError.HttpFailure(code, "ElevenLabs token request failed (HTTP $code).")
            }
        } catch (e: ElevenLabsError) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ElevenLabsError.Timeout("Timed out requesting ElevenLabs token.")
        } catch (e: IOException) {
            throw ElevenLabsError.NetworkUnavailable("Network unavailable: ${e.message}")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun transcribeSpeechWav(
        wavBytes: ByteArray,
        languageCode: String = "en",
        modelId: String = "scribe_v2"
    ): String = withContext(Dispatchers.IO) {
        val prefs = consentManager.state.value
        val proxyUrl = prefs.proxyBaseUrl.trim().trimEnd('/')
        val proxyToken = consentManager.getProxyAuthToken()
        val directKey = consentManager.getDirectApiKey()

        val useProxy = proxyUrl.isNotBlank() && proxyToken.isNotBlank()
        if (!useProxy && directKey.isBlank()) {
            throw ElevenLabsError.InvalidCredentials(
                "No ElevenLabs backend proxy or user API key configured in Voice Settings."
            )
        }

        if (useProxy) {
            try {
                return@withContext executeSttMultipartPost(
                    endpointUrl = "$proxyUrl/v1/stt",
                    authHeaderName = "Authorization",
                    authHeaderValue = "Bearer $proxyToken",
                    wavBytes = wavBytes,
                    languageCode = languageCode,
                    modelId = modelId
                )
            } catch (proxyErr: Exception) {
                if (directKey.isBlank()) throw proxyErr
            }
        }

        executeSttMultipartPost(
            endpointUrl = "${ElevenLabsConfig.DIRECT_API_BASE_URL}/v1/speech-to-text",
            authHeaderName = "xi-api-key",
            authHeaderValue = directKey,
            wavBytes = wavBytes,
            languageCode = languageCode,
            modelId = modelId
        )
    }

    private fun executeSttMultipartPost(
        endpointUrl: String,
        authHeaderName: String,
        authHeaderValue: String,
        wavBytes: ByteArray,
        languageCode: String,
        modelId: String
    ): String {
        val boundary = "----MnemoSttBoundary${System.currentTimeMillis()}"
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = ElevenLabsConfig.CONNECT_TIMEOUT_MS
                readTimeout = ElevenLabsConfig.READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                setRequestProperty("Accept", "application/json")
                setRequestProperty(authHeaderName, authHeaderValue)
            }

            connection.outputStream.use { out ->
                val writer = out.bufferedWriter(Charsets.UTF_8)
                writer.append("--$boundary\r\n")
                writer.append("Content-Disposition: form-data; name=\"model_id\"\r\n\r\n$modelId\r\n")
                writer.append("--$boundary\r\n")
                writer.append("Content-Disposition: form-data; name=\"language_code\"\r\n\r\n$languageCode\r\n")
                writer.append("--$boundary\r\n")
                writer.append("Content-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\n")
                writer.append("Content-Type: audio/wav\r\n\r\n")
                writer.flush()
                out.write(wavBytes)
                out.flush()
                writer.append("\r\n--$boundary--\r\n")
                writer.flush()
            }

            val code = connection.responseCode
            if (code in 200..299) {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                return JSONObject(body).optString("text", "").trim()
            }
            throw when (code) {
                401, 403 -> ElevenLabsError.InvalidCredentials("ElevenLabs STT auth rejected (HTTP $code).")
                429 -> ElevenLabsError.QuotaExhausted("ElevenLabs STT rate/quota limit reached.")
                else -> ElevenLabsError.HttpFailure(code, "ElevenLabs STT failed (HTTP $code)")
            }
        } catch (e: ElevenLabsError) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ElevenLabsError.Timeout("ElevenLabs STT timed out.")
        } catch (e: IOException) {
            throw ElevenLabsError.NetworkUnavailable("ElevenLabs STT network unavailable: ${e.message}")
        } finally {
            connection?.disconnect()
        }
    }

    suspend fun checkProxyHealth(): Boolean = withContext(Dispatchers.IO) {
        val proxyUrl = consentManager.state.value.proxyBaseUrl.trim().trimEnd('/')
        if (proxyUrl.isBlank()) return@withContext false
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("$proxyUrl/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 5_000
            }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    private fun executeBytesPost(
        endpointUrl: String,
        jsonBody: String,
        authHeaderName: String,
        authHeaderValue: String,
        acceptHeader: String = "audio/mpeg"
    ): ByteArray {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = ElevenLabsConfig.CONNECT_TIMEOUT_MS
                readTimeout = ElevenLabsConfig.READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty(authHeaderName, authHeaderValue)
            }

            connection.outputStream.use { out ->
                out.write(jsonBody.toByteArray(Charsets.UTF_8))
            }

            val code = connection.responseCode
            if (code in 200..299) {
                return connection.inputStream.use { it.readBytes() }
            }

            val errMsg = try {
                connection.errorStream?.bufferedReader()?.use { it.readText() }?.take(240) ?: "Request rejected"
            } catch (_: Exception) {
                "Request rejected"
            }

            throw when (code) {
                401, 403 -> ElevenLabsError.InvalidCredentials("Authentication rejected (HTTP $code).")
                404 -> ElevenLabsError.InvalidVoice("Requested voice or agent not found (HTTP 404).")
                429 -> ElevenLabsError.QuotaExhausted("ElevenLabs quota or rate limit reached (HTTP 429).")
                else -> ElevenLabsError.HttpFailure(code, errMsg)
            }
        } catch (e: ElevenLabsError) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ElevenLabsError.Timeout("Connection timed out while contacting voice service.")
        } catch (e: IOException) {
            throw ElevenLabsError.NetworkUnavailable("Network error: ${e.message ?: "disconnected"}")
        } finally {
            connection?.disconnect()
        }
    }
}
