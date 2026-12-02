package com.mnemo.app.feature.gmail

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.security.KeyStoreProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object FlavorEmailConnectorFactory {
    private val authScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val gmailScopes = listOf(
        Scope("https://www.googleapis.com/auth/gmail.readonly"),
        Scope("https://www.googleapis.com/auth/userinfo.email")
    )

    fun create(context: Context, keyStoreProvider: KeyStoreProvider): EmailConnector =
        AndroidGmailConnector(context, GmailOAuthManager(context, keyStoreProvider))

    fun getGmailClientId(emailConnector: EmailConnector): String =
        (emailConnector as? AndroidGmailConnector)?.oauthManager?.getClientId().orEmpty()

    fun saveGmailClientId(emailConnector: EmailConnector, clientId: String) {
        (emailConnector as? AndroidGmailConnector)?.oauthManager?.saveClientId(clientId)
    }

    fun buildGmailSignInIntent(emailConnector: EmailConnector): Intent? =
        (emailConnector as? AndroidGmailConnector)?.oauthManager?.buildAuthorizationIntent()

    fun startNativeGmailSignIn(
        emailConnector: EmailConnector,
        activity: Activity,
        onLaunchIntentSender: (IntentSender) -> Unit,
        onAuthorized: () -> Unit,
        onFallbackBrowser: (Intent?) -> Unit,
        onError: (String) -> Unit
    ) {
        val gmail = emailConnector as? AndroidGmailConnector
        if (gmail == null) {
            onError("Gmail connector unavailable in this build.")
            return
        }
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(gmailScopes)
            .build()

        Identity.getAuthorizationClient(activity)
            .authorize(request)
            .addOnSuccessListener { result ->
                val pending = result.pendingIntent
                val token = result.accessToken
                when {
                    result.hasResolution() && pending != null -> {
                        onLaunchIntentSender(pending.intentSender)
                    }
                    !token.isNullOrBlank() -> {
                        authScope.launch {
                            val saved = gmail.oauthManager.savePlayServicesAccessToken(token)
                            if (saved) onAuthorized() else onError("Failed to store Gmail session.")
                        }
                    }
                    else -> onFallbackBrowser(gmail.oauthManager.buildAuthorizationIntent())
                }
            }
            .addOnFailureListener { err ->
                val statusCode = (err as? ApiException)?.statusCode
                if (statusCode == CommonStatusCodes.API_NOT_CONNECTED ||
                    statusCode == CommonStatusCodes.SERVICE_VERSION_UPDATE_REQUIRED
                ) {
                    onFallbackBrowser(gmail.oauthManager.buildAuthorizationIntent())
                } else {
                    val hint = when (statusCode) {
                        10 -> "Error 10: Register ${activity.packageName} + debug SHA-1 in Google Cloud Console."
                        else -> "If you see 'Error 403: access_denied', add your Gmail address to Test users in Google Cloud Console -> OAuth consent screen -> Audience."
                    }
                    onError("Google sign-in failed (code ${statusCode ?: "unknown"}): $hint")
                }
            }
    }

    fun handleNativeGmailSignInResult(
        emailConnector: EmailConnector,
        activity: Activity,
        data: Intent?,
        onAuthorized: () -> Unit,
        onError: (String) -> Unit
    ) {
        val gmail = emailConnector as? AndroidGmailConnector ?: return
        if (data == null) {
            onError("Gmail sign-in cancelled.")
            return
        }
        try {
            val result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (!token.isNullOrBlank()) {
                authScope.launch {
                    val saved = gmail.oauthManager.savePlayServicesAccessToken(token)
                    if (saved) onAuthorized() else onError("Failed to save Gmail access token.")
                }
            } else {
                onError("Google authorization did not return a Gmail token.")
            }
        } catch (e: ApiException) {
            if (e.statusCode == CommonStatusCodes.CANCELED) {
                onError("Gmail sign-in cancelled.")
            } else {
                onError("Google sign-in failed (code ${e.statusCode}).")
            }
        } catch (e: Exception) {
            onError("Google sign-in failed: ${e.message ?: "unknown error"}")
        }
    }
}
