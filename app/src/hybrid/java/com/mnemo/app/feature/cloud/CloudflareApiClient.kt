package com.mnemo.app.feature.cloud

import android.util.Base64
import com.mnemo.core.security.EncryptedArchivePayload
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class WorkerSessionResponse(
    val ownerId: String,
    val sessionToken: String,
    val expiresAtMs: Long
)

data class RemoteArchiveItemResult(
    val memoryId: String,
    val objectKey: String,
    val nonce: String,
    val ciphertextSize: Long,
    val ciphertextChecksum: String,
    val encryptionVersion: Int,
    val archivedAt: Long,
    val syncStatus: String,
    val deduplicated: Boolean = false
)

data class RemoteArchiveBatchItemOutcome(
    val memoryId: String,
    val succeeded: Boolean,
    val errorCode: String? = null,
    val item: RemoteArchiveItemResult? = null
)

data class RemoteArchiveDownload(
    val memoryId: String,
    val objectKey: String,
    val nonce: String,
    val ciphertextBytes: ByteArray,
    val ciphertextChecksum: String,
    val encryptionVersion: Int,
    val archivedAt: Long
)

data class RemoteStorageUsageDto(
    val ownerId: String,
    val usedBytes: Long,
    val quotaBytes: Long,
    val recordCount: Int,
    val nearQuotaWarning: Boolean
)

/**
 * Minimal, zero-logging HTTPS REST client for Mnemo's Cloudflare Worker (`mnemo-cloud-api`).
 * Uses strict bounded timeouts, payload caps, and never logs request bodies or tokens.
 */
class CloudflareApiClient {

    fun checkHealth(workerBaseUrl: String): Boolean {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank()) return false
        return try {
            val conn = openConnection("$base/health", "GET", null)
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }

    fun createSession(workerBaseUrl: String, googleIdToken: String): WorkerSessionResponse? {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank() || googleIdToken.isBlank()) return null
        return try {
            val payload = JSONObject().put("idToken", googleIdToken).toString()
            val res = executeJsonRequest("$base/v1/auth/session", "POST", null, payload) ?: return null
            val ownerId = res.optString("ownerId", "")
            val sessionToken = res.optString("sessionToken", "")
            val expiresAt = res.optLong("expiresAt", 0L)
            if (ownerId.isBlank() || sessionToken.isBlank()) return null
            WorkerSessionResponse(ownerId, sessionToken, expiresAt)
        } catch (_: Exception) {
            null
        }
    }

    fun uploadBatch(
        workerBaseUrl: String,
        sessionToken: String,
        payloads: List<EncryptedArchivePayload>,
        idempotencyPrefix: String
    ): List<RemoteArchiveBatchItemOutcome>? {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank() || sessionToken.isBlank() || payloads.isEmpty()) return null

        val itemsArray = JSONArray()
        for (p in payloads) {
            if (p.ciphertextBytes.size > com.mnemo.core.model.cloud.CloudStorageUsage.MAX_RECORD_PAYLOAD_BYTES) {
                continue
            }
            val b64 = Base64.encodeToString(p.ciphertextBytes, Base64.NO_WRAP)
            itemsArray.put(
                JSONObject().apply {
                    put("memoryId", p.memoryId)
                    put("nonce", p.nonceBase64)
                    put("ciphertextBase64", b64)
                    put("ciphertextChecksum", p.ciphertextChecksumSha256)
                    put("encryptionVersion", p.encryptionVersion)
                    put("idempotencyKey", "${idempotencyPrefix}_${p.memoryId}")
                }
            )
        }
        if (itemsArray.length() == 0) return null
        val body = JSONObject().put("items", itemsArray).toString()
        val json = executeJsonRequest("$base/v1/memories/archive/batch", "POST", sessionToken, body) ?: return null
        val resultsArr = json.optJSONArray("results") ?: return null
        val out = mutableListOf<RemoteArchiveBatchItemOutcome>()
        for (i in 0 until resultsArr.length()) {
            val entry = resultsArr.optJSONObject(i) ?: continue
            val memId = entry.optString("memoryId", "")
            val status = entry.optString("status", "FAILED")
            val succeeded = status == "UPLOADED" || status == "DEDUPLICATED"
            val itemObj = entry.optJSONObject("item")?.let { parseItemDto(it, deduplicated = status == "DEDUPLICATED") }
            out += RemoteArchiveBatchItemOutcome(
                memoryId = memId,
                succeeded = succeeded,
                errorCode = entry.optString("errorCode", "").ifBlank { null },
                item = itemObj
            )
        }
        return out
    }

    fun downloadEncryptedArchive(
        workerBaseUrl: String,
        sessionToken: String,
        memoryId: String
    ): RemoteArchiveDownload? {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank() || sessionToken.isBlank()) return null
        val encoded = URLEncoder.encode(memoryId, "UTF-8")
        val json = executeJsonRequest("$base/v1/memories/$encoded", "GET", sessionToken, null) ?: return null
        val b64 = json.optString("ciphertextBase64", "")
        if (b64.isBlank()) return null
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        return RemoteArchiveDownload(
            memoryId = json.optString("memoryId", memoryId),
            objectKey = json.optString("objectKey", "d1://mnemo-metadata/$memoryId"),
            nonce = json.optString("nonce", ""),
            ciphertextBytes = bytes,
            ciphertextChecksum = json.optString("ciphertextChecksum", ""),
            encryptionVersion = json.optInt("encryptionVersion", 1),
            archivedAt = json.optLong("archivedAt", System.currentTimeMillis())
        )
    }

    fun deleteEncryptedArchive(
        workerBaseUrl: String,
        sessionToken: String,
        memoryId: String
    ): Boolean {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank() || sessionToken.isBlank()) return false
        val encoded = URLEncoder.encode(memoryId, "UTF-8")
        return executeJsonRequest("$base/v1/memories/$encoded", "DELETE", sessionToken, null) != null
    }

    fun getStorageUsage(workerBaseUrl: String, sessionToken: String): RemoteStorageUsageDto? {
        val base = workerBaseUrl.trim().trimEnd('/')
        if (base.isBlank() || sessionToken.isBlank()) return null
        val json = executeJsonRequest("$base/v1/storage/usage", "GET", sessionToken, null) ?: return null
        return RemoteStorageUsageDto(
            ownerId = json.optString("ownerId", ""),
            usedBytes = json.optLong("usedBytes", 0L),
            quotaBytes = json.optLong("quotaBytes", 0L),
            recordCount = json.optInt("recordCount", 0),
            nearQuotaWarning = json.optBoolean("nearQuotaWarning", false)
        )
    }

    private fun parseItemDto(obj: JSONObject, deduplicated: Boolean): RemoteArchiveItemResult {
        return RemoteArchiveItemResult(
            memoryId = obj.optString("memoryId", ""),
            objectKey = obj.optString("objectKey", ""),
            nonce = obj.optString("nonce", ""),
            ciphertextSize = obj.optLong("ciphertextSize", 0L),
            ciphertextChecksum = obj.optString("ciphertextChecksum", ""),
            encryptionVersion = obj.optInt("encryptionVersion", 1),
            archivedAt = obj.optLong("archivedAt", 0L),
            syncStatus = obj.optString("syncStatus", "COMMITTED"),
            deduplicated = deduplicated
        )
    }

    private fun executeJsonRequest(
        endpoint: String,
        method: String,
        bearerToken: String?,
        jsonBody: String?
    ): JSONObject? {
        val isTelemetryPath = endpoint.contains("/api/telemetry") || endpoint.contains("/api/observability")
        val tWall = System.currentTimeMillis()
        val tNanos = System.nanoTime()
        var statusCode: Int? = null
        var ok = false
        var errCat = "NONE"
        return try {
            val conn = openConnection(endpoint, method, bearerToken)
            if (jsonBody != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            statusCode = code
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.readText().orEmpty()
            if (code in 200..299 && text.isNotBlank()) {
                ok = true
                JSONObject(text)
            } else {
                errCat = "HTTP_$code"
                null
            }
        } catch (e: Exception) {
            errCat = e.javaClass.simpleName
            null
        } finally {
            if (!isTelemetryPath) {
                val op = when {
                    endpoint.contains("/v1/auth/session") -> "CLOUD_AUTHENTICATION"
                    endpoint.contains("/v1/memories/archive") -> "CLOUD_UPLOAD"
                    endpoint.contains("/v1/memories/") -> if (method == "GET") "CLOUD_DOWNLOAD" else "CLOUD_ARCHIVE_DELETE"
                    endpoint.endsWith("/health") -> "CLOUD_HEALTH_CHECK"
                    else -> "CLOUDFLARE_API"
                }
                com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                    operationName = op,
                    eventType = com.mnemo.core.model.telemetry.TelemetryEventType.HTTP_REQUEST,
                    startedAtWallMs = tWall,
                    startedNanos = tNanos,
                    success = ok,
                    httpStatus = statusCode,
                    errorCategory = errCat
                )
            }
        }
    }

    private fun openConnection(endpoint: String, method: String, bearerToken: String?): HttpURLConnection {
        return (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
    }
}
