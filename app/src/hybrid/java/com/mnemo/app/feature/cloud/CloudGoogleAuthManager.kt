package com.mnemo.app.feature.cloud

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.mnemo.app.BuildConfig
import com.mnemo.app.feature.settings.AppPreferencesManager
import com.mnemo.core.model.security.KeyStoreProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class CloudSessionBundle(
    val ownerId: String,
    val sessionToken: String,
    val expiresAtMs: Long,
    val email: String?,
    val googleIdToken: String
)

/**
 * Manages Google identity sign-in (`requestIdToken`) strictly separate from Gmail's `gmail.readonly` OAuth token,
 * exchanges verified Google ID tokens with Mnemo's Cloudflare Worker (`/v1/auth/session`),
 * and persists the resulting short-lived session encrypted under [KeyStoreProvider.CLOUD_SESSION_KEY_ALIAS].
 */
class CloudGoogleAuthManager(
    private val context: Context,
    private val keyStoreProvider: KeyStoreProvider,
    private val preferencesManager: AppPreferencesManager,
    private val apiClient: CloudflareApiClient
) {
    private val lock = Any()
    private val sessionFile = File(File(context.filesDir, "security"), SESSION_FILE_NAME)

    private val _accountStatus = MutableStateFlow(buildInitialStatus())
    val accountStatus: StateFlow<CloudAccountStatus> = _accountStatus.asStateFlow()

    fun getWorkerBaseUrl(): String {
        return preferencesManager.state.value.cloudWorkerUrl.trim()
            .ifBlank { BuildConfig.CLOUDFLARE_WORKER_URL.trim().trimEnd('/') }
    }

    fun setWorkerBaseUrl(url: String) {
        preferencesManager.setCloudWorkerUrl(url)
        refreshStatus()
    }

    fun getWebClientId(): String {
        return preferencesManager.state.value.cloudWebClientId.trim()
            .ifBlank { BuildConfig.GOOGLE_WEB_CLIENT_ID.trim() }
    }

    fun setWebClientId(clientId: String) {
        preferencesManager.setCloudWebClientId(clientId)
        refreshStatus()
    }

    fun activeOwnerId(): String {
        return loadSessionBundle()?.ownerId ?: "default"
    }

    fun buildGoogleSignInIntent(activity: Activity): Intent? {
        val webClientId = getWebClientId()
        if (webClientId.isBlank()) {
            _accountStatus.value = buildInitialStatus(
                detailOverride = "Configure GOOGLE_WEB_CLIENT_ID first before signing in to Cloudflare Sync."
            )
            return null
        }
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webClientId)
            .requestEmail()
            .build()
        return GoogleSignIn.getClient(activity, gso).signInIntent
    }

    suspend fun handleGoogleSignInResult(data: Intent?): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(data)
            val account = task.getResult(ApiException::class.java)
            val idToken = account.idToken?.trim().orEmpty()
            val email = account.email?.trim()
            if (idToken.isBlank()) {
                _accountStatus.value = buildInitialStatus(
                    detailOverride = "Google Sign-In did not return a Web Client ID token."
                )
                return@withContext false
            }
            exchangeIdTokenAndSaveSession(idToken, email)
        } catch (e: ApiException) {
            val detail = if (e.statusCode == 10) {
                val sha1 = computeSigningSha1() ?: "unknown"
                val webId = getWebClientId()
                val sameAsAndroid = webId.isNotBlank() && webId == BuildConfig.GOOGLE_OAUTH_CLIENT_ID.trim()
                val hint = if (sameAsAndroid) {
                    "GOOGLE_WEB_CLIENT_ID is falling back to GOOGLE_OAUTH_CLIENT_ID (likely an Android Client ID, not Web Application)."
                } else {
                    "Verify GCP Project has BOTH an Android client (${context.packageName} · SHA-1 $sha1) AND Web Client ID ($webId)."
                }
                "Google Sign-In Error 10 (DEVELOPER_ERROR): $hint"
            } else {
                "Google sign-in failed (code ${e.statusCode})."
            }
            _accountStatus.value = buildInitialStatus(detailOverride = detail)
            false
        } catch (_: Exception) {
            _accountStatus.value = buildInitialStatus(
                detailOverride = "Unable to complete Cloudflare identity verification."
            )
            false
        }
    }

    suspend fun exchangeIdTokenAndSaveSession(idToken: String, email: String?): Boolean = withContext(Dispatchers.IO) {
        val workerUrl = getWorkerBaseUrl()
        if (workerUrl.isBlank()) {
            _accountStatus.value = buildInitialStatus(
                detailOverride = "Set the Cloudflare Worker API URL in Storage & Cloud settings."
            )
            return@withContext false
        }

        val sessionRes = apiClient.createSession(workerUrl, idToken)
        if (sessionRes == null) {
            _accountStatus.value = buildInitialStatus(
                detailOverride = "Cloudflare Worker rejected or could not verify Google ID token."
            )
            return@withContext false
        }

        // Prevent stale session data leakage across account switching
        val existing = loadSessionBundle()
        if (existing != null && existing.ownerId != sessionRes.ownerId) {
            wipeSessionFile()
        }

        saveSessionBundle(
            CloudSessionBundle(
                ownerId = sessionRes.ownerId,
                sessionToken = sessionRes.sessionToken,
                expiresAtMs = sessionRes.expiresAtMs,
                email = email,
                googleIdToken = idToken
            )
        )
        refreshStatus()
        true
    }

    suspend fun getValidSessionToken(): CloudSessionBundle? = withContext(Dispatchers.IO) {
        val bundle = loadSessionBundle() ?: return@withContext null
        val now = System.currentTimeMillis()
        if (bundle.sessionToken.isNotBlank() && now < bundle.expiresAtMs - 60_000L) {
            return@withContext bundle
        }

        // Attempt silent re-authentication via Google Play Services if session expired
        val webClientId = getWebClientId()
        val workerUrl = getWorkerBaseUrl()
        if (webClientId.isNotBlank() && workerUrl.isNotBlank()) {
            val existingAcct = GoogleSignIn.getLastSignedInAccount(context)
            val freshToken = existingAcct?.idToken?.takeIf { it.isNotBlank() } ?: bundle.googleIdToken
            if (freshToken.isNotBlank()) {
                val renewed = apiClient.createSession(workerUrl, freshToken)
                if (renewed != null && renewed.ownerId == bundle.ownerId) {
                    val updated = bundle.copy(
                        sessionToken = renewed.sessionToken,
                        expiresAtMs = renewed.expiresAtMs,
                        googleIdToken = freshToken
                    )
                    saveSessionBundle(updated)
                    refreshStatus()
                    return@withContext updated
                }
            }
        }
        refreshStatus()
        null
    }

    suspend fun disconnectAccount(): Boolean = withContext(Dispatchers.IO) {
        try {
            val webClientId = getWebClientId()
            if (webClientId.isNotBlank()) {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken(webClientId)
                    .build()
                GoogleSignIn.getClient(context, gso).signOut()
            }
        } catch (_: Exception) {}
        wipeSessionFile()
        preferencesManager.setCloudArchivingEnabled(false)
        refreshStatus()
        true
    }

    fun refreshStatus(): CloudAccountStatus {
        val next = buildInitialStatus()
        _accountStatus.value = next
        return next
    }

    private fun buildInitialStatus(detailOverride: String? = null): CloudAccountStatus {
        val workerUrl = getWorkerBaseUrl()
        val clientId = getWebClientId()
        val session = loadSessionBundle()
        val signedIn = session != null && session.ownerId.isNotBlank()

        val detail = detailOverride ?: when {
            workerUrl.isBlank() -> "Configure Cloudflare Worker URL in Cloud Settings to enable remote archive."
            clientId.isBlank() -> "Configure GOOGLE_WEB_CLIENT_ID to sign in for Cloudflare sync."
            signedIn -> "Verified Cloudflare identity (${session?.email ?: session?.ownerId})"
            else -> "Ready to sign in with Google identity for encrypted Cloudflare archive."
        }
        return CloudAccountStatus(
            isSupportedInBuild = true,
            isSignedIn = signedIn,
            ownerId = session?.ownerId,
            email = session?.email,
            workerUrl = workerUrl,
            webClientId = clientId,
            statusDetail = detail
        )
    }

    private fun saveSessionBundle(bundle: CloudSessionBundle) {
        synchronized(lock) {
            val json = JSONObject().apply {
                put("owner_id", bundle.ownerId)
                put("session_token", bundle.sessionToken)
                put("expires_at", bundle.expiresAtMs)
                put("email", bundle.email ?: "")
                put("google_id_token", bundle.googleIdToken)
            }.toString()
            sessionFile.parentFile?.mkdirs()
            val encrypted = keyStoreProvider.encryptWithAlias(
                KeyStoreProvider.CLOUD_SESSION_KEY_ALIAS,
                json.toByteArray(Charsets.UTF_8)
            )
            sessionFile.writeBytes(encrypted)
        }
    }

    private fun loadSessionBundle(): CloudSessionBundle? {
        synchronized(lock) {
            if (!sessionFile.exists() || sessionFile.length() == 0L) return null
            return try {
                val plain = keyStoreProvider.decryptWithAlias(
                    KeyStoreProvider.CLOUD_SESSION_KEY_ALIAS,
                    sessionFile.readBytes()
                )
                val obj = JSONObject(String(plain, Charsets.UTF_8))
                CloudSessionBundle(
                    ownerId = obj.optString("owner_id", ""),
                    sessionToken = obj.optString("session_token", ""),
                    expiresAtMs = obj.optLong("expires_at", 0L),
                    email = obj.optString("email", "").ifBlank { null },
                    googleIdToken = obj.optString("google_id_token", "")
                ).takeIf { it.ownerId.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun wipeSessionFile() {
        synchronized(lock) {
            if (sessionFile.exists()) {
                try {
                    sessionFile.writeBytes(ByteArray(sessionFile.length().toInt()))
                } catch (_: Exception) {}
                sessionFile.delete()
            }
        }
    }

    private fun computeSigningSha1(): String? {
        return try {
            val pm = context.packageManager
            val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                info.signatures?.firstOrNull()?.toByteArray()
            } ?: return null
            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { "%02X".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val SESSION_FILE_NAME = "mnemo_cloud_session.bin"
    }
}
