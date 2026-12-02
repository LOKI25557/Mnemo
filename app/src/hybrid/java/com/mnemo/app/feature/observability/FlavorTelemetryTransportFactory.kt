package com.mnemo.app.feature.observability

import com.mnemo.core.model.telemetry.TelemetryEventRecord
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class HybridCloudflareTelemetryTransport : TelemetryUploadTransport {
    override fun isSupported(): Boolean = true

    override suspend fun checkHealth(workerBaseUrl: String): CloudHealthProbeResult {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) {
            return CloudHealthProbeResult(
                workerReachable = false,
                d1Connected = false,
                statusCode = null,
                latencyMs = null,
                detail = "Worker URL not configured"
            )
        }
        val tNanos = System.nanoTime()
        return try {
            val conn = (URL("$base/health").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            val latencyMs = ((System.nanoTime() - tNanos) / 1_000_000L).coerceAtLeast(1L)
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            if (code in 200..299 && body.isNotBlank()) {
                val json = runCatching { JSONObject(body) }.getOrNull()
                val bindings = json?.optJSONObject("bindings")
                val d1Ok = bindings?.optBoolean("d1Connected", bindings.optBoolean("d1", false)) ?: false
                CloudHealthProbeResult(
                    workerReachable = true,
                    d1Connected = d1Ok,
                    statusCode = code,
                    latencyMs = latencyMs,
                    detail = if (d1Ok) "Cloudflare Worker + D1 verified (${latencyMs}ms)" else "Worker reachable, D1 check pending"
                )
            } else {
                CloudHealthProbeResult(
                    workerReachable = code < 500,
                    d1Connected = false,
                    statusCode = code,
                    latencyMs = latencyMs,
                    detail = "Health check HTTP $code"
                )
            }
        } catch (e: Exception) {
            CloudHealthProbeResult(
                workerReachable = false,
                d1Connected = false,
                statusCode = null,
                latencyMs = null,
                detail = e.javaClass.simpleName
            )
        }
    }

    override suspend fun uploadBatch(workerBaseUrl: String, events: List<TelemetryEventRecord>): TelemetryUploadOutcome {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) {
            return TelemetryUploadOutcome(
                accepted = false,
                errorCategory = "MISSING_URL",
                detail = "Worker URL not configured"
            )
        }
        if (events.isEmpty()) {
            return TelemetryUploadOutcome(accepted = true, detail = "Nothing queued")
        }
        return try {
            val sanitizedEvents = events.filter { ev ->
                ev.operationName in ALLOWED_CLOUD_TELEMETRY_OPS
            }
            if (sanitizedEvents.isEmpty()) {
                return TelemetryUploadOutcome(accepted = true, detail = "No allowlisted telemetry events to transmit")
            }
            val arr = JSONArray()
            for (ev in sanitizedEvents) {
                val coarseStarted = (ev.startedAt / COARSE_BUCKET_MS) * COARSE_BUCKET_MS
                val coarseCompleted = (ev.completedAt / COARSE_BUCKET_MS) * COARSE_BUCKET_MS
                val coarseDuration = ((ev.durationMs + 5L) / 10L) * 10L
                val safeHttpBucket = when (val st = ev.httpStatus) {
                    null -> JSONObject.NULL
                    in 200..299 -> 200
                    in 400..499 -> 400
                    in 500..599 -> 500
                    else -> JSONObject.NULL
                }
                val safeError = sanitizeErrorCategory(ev.errorCategory, ev.httpStatus, ev.success)
                arr.put(
                    JSONObject().apply {
                        put("eventId", ev.eventId)
                        put("deviceId", ObservabilityManager.ANON_AGG_DEVICE_ID)
                        put("sessionId", ObservabilityManager.ANON_AGG_SESSION_ID)
                        put("operationName", ev.operationName)
                        put("eventType", ev.eventType.name)
                        put("startedAt", coarseStarted)
                        put("completedAt", coarseCompleted)
                        put("durationMs", coarseDuration)
                        put("success", ev.success)
                        put("httpStatus", safeHttpBucket)
                        put("errorCategory", safeError)
                        put("networkStatus", "AGGREGATE")
                        put("appFlavor", ev.appFlavor)
                    }
                )
            }
            val body = JSONObject().put("events", arr).toString()
            val conn = (URL("$base/api/telemetry/events").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val respText = stream?.bufferedReader()?.readText().orEmpty()
            if (code in 200..299) {
                val parsed = runCatching { JSONObject(respText) }.getOrNull()
                val acceptedCnt = parsed?.optInt("accepted", events.size) ?: events.size
                TelemetryUploadOutcome(
                    accepted = true,
                    statusCode = code,
                    acceptedCount = acceptedCnt,
                    detail = "Uploaded $acceptedCnt telemetry event(s) (HTTP $code)"
                )
            } else {
                TelemetryUploadOutcome(
                    accepted = false,
                    statusCode = code,
                    errorCategory = "HTTP_$code",
                    detail = "Server returned HTTP $code"
                )
            }
        } catch (e: Exception) {
            TelemetryUploadOutcome(
                accepted = false,
                statusCode = null,
                errorCategory = e.javaClass.simpleName,
                detail = e.javaClass.simpleName
            )
        }
    }

    override suspend fun sendHeartbeat(
        workerBaseUrl: String,
        deviceId: String,
        sessionId: String,
        appFlavor: String,
        networkStatus: String
    ): Boolean {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) return false
        return try {
            val body = JSONObject().apply {
                put("deviceId", deviceId)
                put("sessionId", sessionId)
                put("appFlavor", appFlavor)
                put("networkStatus", networkStatus)
            }.toString()
            val conn = (URL("$base/api/telemetry/heartbeat").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 5_000
                readTimeout = 6_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }
    private fun sanitizeErrorCategory(raw: String, httpStatus: Int?, success: Boolean): String {
        if (success) return "NONE"
        return when {
            httpStatus != null && httpStatus in 401..403 -> "AUTH_ERROR"
            httpStatus != null && httpStatus in 400..499 -> "HTTP_4XX"
            httpStatus != null && httpStatus >= 500 -> "HTTP_5XX"
            raw.contains("TIMEOUT", ignoreCase = true) -> "TIMEOUT"
            raw.contains("AUTH", ignoreCase = true) || raw.contains("CREDENTIAL", ignoreCase = true) -> "AUTH_ERROR"
            raw.contains("ENCRYPT", ignoreCase = true) || raw.contains("DECRYPT", ignoreCase = true) -> "CRYPTO_ERROR"
            else -> "OPERATION_ERROR"
        }
    }

    companion object {
        private const val COARSE_BUCKET_MS = 300_000L // 5-minute coarsening avoids precise activity timestamps
        val ALLOWED_CLOUD_TELEMETRY_OPS = setOf(
            "APP_LAUNCH",
            "VOICE_LISTEN_START",
            "SPEECH_RECOGNITION",
            "LOCAL_MEMORY_SEARCH",
            "LOCAL_MEMORY_SAVE",
            "PRIVACY_CLASSIFICATION",
            "ENCRYPTION",
            "LOCAL_DECRYPTION",
            "CLOUD_HEALTH_CHECK",
            "CLOUD_AUTHENTICATION",
            "CLOUD_UPLOAD",
            "CLOUD_DOWNLOAD",
            "CLOUD_ARCHIVE_DELETE",
            "CLOUD_SYNC",
            "SYNC_RETRY",
            "MEMORY_UPDATE",
            "GMAIL_SYNC",
            "ASSISTANT_RESPONSE",
            "ELEVENLABS_TTS"
        )
    }
}

object FlavorTelemetryTransportFactory {
    fun create(): TelemetryUploadTransport = HybridCloudflareTelemetryTransport()
}
