package com.mnemo.app.feature.gmail

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.mnemo.app.BuildConfig
import com.mnemo.core.model.connector.EmailAuthState
import com.mnemo.core.model.connector.GmailSetupStatus
import com.mnemo.core.model.security.KeyStoreProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Manages read-only Google OAuth 2.0 (PKCE) authorization and Hardware-Keystore-encrypted
 * token persistence for Gmail integration.
 *
 * Security guarantees:
 * - Zero hardcoded OAuth secrets in source code.
 * - Uses strict read-only scope (`gmail.readonly`).
 * - Tokens are encrypted using [KeyStoreProvider.GMAIL_OAUTH_KEY_ALIAS] in `files/security/mnemo_gmail_oauth.bin`.
 */
class GmailOAuthManager(
    private val context: Context,
    private val keyStoreProvider: KeyStoreProvider
) {
    private val lock = Any()
    private val tokenFile = File(File(context.filesDir, "security"), TOKEN_FILE_NAME)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var pendingCodeVerifier: String? = null

    @Volatile
    private var pendingStateToken: String? = null

    private val _status = MutableStateFlow(buildInitialStatus())
    val status: StateFlow<GmailSetupStatus> = _status.asStateFlow()

    fun getClientId(): String {
        val saved = (prefs.getString(KEY_CLIENT_ID, "") ?: "").trim()
        return saved.ifBlank { BuildConfig.GOOGLE_OAUTH_CLIENT_ID.trim() }
    }

    fun saveClientId(clientId: String) {
        prefs.edit().putString(KEY_CLIENT_ID, clientId.trim()).apply()
        refreshStatusState()
    }

    fun buildAuthorizationIntent(): Intent? {
        val clientId = getClientId()
        if (clientId.isBlank()) return null

        val verifier = generateCodeVerifier()
        val challenge = computeCodeChallenge(verifier)
        val state = generateCodeVerifier().take(24)
        pendingCodeVerifier = verifier
        pendingStateToken = state

        val redirectUri = getRedirectUri()
        val authUri = Uri.parse(AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .appendQueryParameter("state", state)
            .build()

        _status.value = _status.value.copy(
            authState = EmailAuthState.AWAITING_AUTHORIZATION,
            statusDetail = "Waiting for Google sign-in confirmation in browser..."
        )
        return Intent(Intent.ACTION_VIEW, authUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun handleAuthorizationRedirect(callbackUri: Uri?): Boolean = withContext(Dispatchers.IO) {
        if (callbackUri == null) return@withContext false
        val error = callbackUri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            _status.value = _status.value.copy(
                authState = EmailAuthState.ERROR,
                statusDetail = "Google OAuth cancelled or denied ($error)."
            )
            return@withContext false
        }

        val stateParam = callbackUri.getQueryParameter("state")
        val code = callbackUri.getQueryParameter("code")
        val verifier = pendingCodeVerifier
        if (code.isNullOrBlank() || verifier.isNullOrBlank() || stateParam != pendingStateToken) {
            _status.value = _status.value.copy(
                authState = EmailAuthState.ERROR,
                statusDetail = "OAuth state mismatch or missing authorization code."
            )
            return@withContext false
        }

        val clientId = getClientId()
        if (clientId.isBlank()) return@withContext false

        return@withContext try {
            val formBody = buildFormBody(
                mapOf(
                    "client_id" to clientId,
                    "code" to code,
                    "code_verifier" to verifier,
                    "grant_type" to "authorization_code",
                    "redirect_uri" to getRedirectUri()
                )
            )
            val json = postForm(TOKEN_ENDPOINT, formBody)
            val accessToken = json.optString("access_token", "")
            val refreshToken = json.optString("refresh_token", "")
            val expiresIn = json.optLong("expires_in", 3600L)
            if (accessToken.isBlank()) return@withContext false

            val email = fetchUserEmail(accessToken)
            saveTokenBundle(
                TokenBundle(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L - 60_000L,
                    connectedEmail = email
                )
            )
            pendingCodeVerifier = null
            pendingStateToken = null
            refreshStatusState()
            true
        } catch (e: Exception) {
            _status.value = _status.value.copy(
                authState = EmailAuthState.ERROR,
                statusDetail = "Token exchange failed: ${e.message ?: "unknown error"}"
            )
            false
        }
    }

    suspend fun savePlayServicesAccessToken(accessToken: String): Boolean = withContext(Dispatchers.IO) {
        val cleanToken = accessToken.trim()
        if (cleanToken.isBlank()) return@withContext false
        val email = fetchUserEmail(cleanToken)
        saveTokenBundle(
            TokenBundle(
                accessToken = cleanToken,
                refreshToken = "",
                expiresAtMs = System.currentTimeMillis() + 50L * 60_000L,
                connectedEmail = email
            )
        )
        pendingCodeVerifier = null
        pendingStateToken = null
        refreshStatusState()
        true
    }

    suspend fun forceRefreshAccessToken(): String? = withContext(Dispatchers.IO) {
        val bundle = loadTokenBundle() ?: return@withContext null
        val refresh = bundle.refreshToken
        val clientId = getClientId()
        if (refresh.isBlank() || clientId.isBlank()) {
            _status.value = _status.value.copy(
                authState = EmailAuthState.TOKEN_EXPIRED,
                statusDetail = "Gmail session expired. Please sign in again."
            )
            return@withContext null
        }

        return@withContext try {
            val formBody = buildFormBody(
                mapOf(
                    "client_id" to clientId,
                    "refresh_token" to refresh,
                    "grant_type" to "refresh_token"
                )
            )
            val json = postForm(TOKEN_ENDPOINT, formBody)
            val newAccess = json.optString("access_token", "")
            val expiresIn = json.optLong("expires_in", 3600L)
            if (newAccess.isBlank()) return@withContext null

            saveTokenBundle(
                bundle.copy(
                    accessToken = newAccess,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L - 60_000L
                )
            )
            refreshStatusState()
            newAccess
        } catch (_: Exception) {
            _status.value = _status.value.copy(
                authState = EmailAuthState.TOKEN_EXPIRED,
                statusDetail = "Could not refresh Gmail token. Reconnect Gmail."
            )
            null
        }
    }

    suspend fun getValidAccessToken(): String? = withContext(Dispatchers.IO) {
        val bundle = loadTokenBundle() ?: return@withContext null
        if (bundle.accessToken.isNotBlank() && System.currentTimeMillis() < bundle.expiresAtMs) {
            return@withContext bundle.accessToken
        }
        forceRefreshAccessToken()
    }

    fun disconnect(): Boolean {
        synchronized(lock) {
            if (tokenFile.exists()) {
                try {
                    val zeros = ByteArray(tokenFile.length().toInt())
                    tokenFile.writeBytes(zeros)
                } catch (_: Exception) {}
                tokenFile.delete()
            }
        }
        pendingCodeVerifier = null
        pendingStateToken = null
        refreshStatusState()
        return true
    }

    fun refreshStatusState(): GmailSetupStatus {
        val updated = buildInitialStatus()
        _status.value = updated
        return updated
    }

    private fun buildInitialStatus(): GmailSetupStatus {
        val clientId = getClientId()
        val bundle = loadTokenBundle()
        if (clientId.isBlank() && bundle == null) {
            return GmailSetupStatus(
                authState = EmailAuthState.MISSING_OAUTH_CONFIG,
                hasClientIdConfigured = false,
                statusDetail = "Add Google OAuth Client ID in Settings → Data Sources → Gmail."
            )
        }
        if (bundle != null && bundle.accessToken.isNotBlank()) {
            val email = bundle.connectedEmail ?: "Authorized Account"
            return GmailSetupStatus(
                authState = EmailAuthState.CONNECTED,
                connectedEmail = email,
                hasClientIdConfigured = clientId.isNotBlank(),
                statusDetail = "Connected read-only as $email"
            )
        }
        return GmailSetupStatus(
            authState = EmailAuthState.DISCONNECTED,
            hasClientIdConfigured = clientId.isNotBlank(),
            statusDetail = "Ready to sign in with read-only Gmail permission."
        )
    }

    private fun saveTokenBundle(bundle: TokenBundle) {
        synchronized(lock) {
            val json = JSONObject().apply {
                put("access_token", bundle.accessToken)
                put("refresh_token", bundle.refreshToken)
                put("expires_at", bundle.expiresAtMs)
                put("connected_email", bundle.connectedEmail ?: "")
            }.toString()
            tokenFile.parentFile?.mkdirs()
            val encrypted = keyStoreProvider.encryptWithAlias(
                KeyStoreProvider.GMAIL_OAUTH_KEY_ALIAS,
                json.toByteArray(Charsets.UTF_8)
            )
            tokenFile.writeBytes(encrypted)
        }
    }

    private fun loadTokenBundle(): TokenBundle? {
        synchronized(lock) {
            if (!tokenFile.exists() || tokenFile.length() == 0L) return null
            return try {
                val decrypted = keyStoreProvider.decryptWithAlias(
                    KeyStoreProvider.GMAIL_OAUTH_KEY_ALIAS,
                    tokenFile.readBytes()
                )
                val obj = JSONObject(String(decrypted, Charsets.UTF_8))
                TokenBundle(
                    accessToken = obj.optString("access_token", ""),
                    refreshToken = obj.optString("refresh_token", ""),
                    expiresAtMs = obj.optLong("expires_at", 0L),
                    connectedEmail = obj.optString("connected_email", "").ifBlank { null }
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun fetchUserEmail(accessToken: String): String? {
        return try {
            val conn = (URL("https://gmail.googleapis.com/gmail/v1/users/me/profile").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Authorization", "Bearer $accessToken")
                connectTimeout = 8_000
                readTimeout = 8_000
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().readText()
                JSONObject(body).optString("emailAddress", "").ifBlank { null }
            } else null
        } catch (_: Exception) {
            null
        }
    }

    private fun postForm(endpoint: String, formBody: String): JSONObject {
        val tWall = System.currentTimeMillis()
        val tNanos = System.nanoTime()
        var statusCode: Int? = null
        var ok = false
        var errCat = "NONE"
        try {
            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                connectTimeout = 10_000
                readTimeout = 12_000
            }
            conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
            statusCode = conn.responseCode
            val stream = if (statusCode in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.readText().orEmpty()
            if (statusCode !in 200..299) {
                errCat = "HTTP_$statusCode"
                val errObj = runCatching { JSONObject(text) }.getOrNull()
                val detail = errObj?.optString("error_description")?.takeIf { it.isNotBlank() }
                    ?: errObj?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "HTTP $statusCode"
                throw IllegalStateException(detail)
            }
            ok = true
            return JSONObject(text)
        } catch (e: Exception) {
            if (errCat == "NONE") errCat = e.javaClass.simpleName
            throw e
        } finally {
            com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                operationName = "GMAIL_AUTH",
                eventType = com.mnemo.core.model.telemetry.TelemetryEventType.HTTP_REQUEST,
                startedAtWallMs = tWall,
                startedNanos = tNanos,
                success = ok,
                httpStatus = statusCode,
                errorCategory = errCat
            )
        }
    }

    private fun buildFormBody(params: Map<String, String>): String =
        params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun computeCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private data class TokenBundle(
        val accessToken: String,
        val refreshToken: String,
        val expiresAtMs: Long,
        val connectedEmail: String?
    )

    fun getRedirectUri(): String = "${BuildConfig.APPLICATION_ID}:/oauth2redirect"

    companion object {
        private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val SCOPES = "https://www.googleapis.com/auth/gmail.readonly https://www.googleapis.com/auth/userinfo.email"
        private const val PREFS_NAME = "mnemo_gmail_oauth_meta"
        private const val KEY_CLIENT_ID = "gmail_oauth_client_id"
        private const val TOKEN_FILE_NAME = "mnemo_gmail_oauth.bin"
    }
}
