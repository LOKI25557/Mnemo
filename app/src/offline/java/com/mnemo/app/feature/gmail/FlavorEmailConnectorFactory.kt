package com.mnemo.app.feature.gmail

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.OfflineUnavailableEmailConnector
import com.mnemo.core.model.security.KeyStoreProvider

object FlavorEmailConnectorFactory {
    fun create(context: Context, keyStoreProvider: KeyStoreProvider): EmailConnector =
        OfflineUnavailableEmailConnector()

    fun getGmailClientId(emailConnector: EmailConnector): String = ""

    fun saveGmailClientId(emailConnector: EmailConnector, clientId: String) = Unit

    fun buildGmailSignInIntent(emailConnector: EmailConnector): Intent? = null

    fun startNativeGmailSignIn(
        emailConnector: EmailConnector,
        activity: Activity,
        onLaunchIntentSender: (IntentSender) -> Unit,
        onAuthorized: () -> Unit,
        onFallbackBrowser: (Intent?) -> Unit,
        onError: (String) -> Unit
    ) {
        onError("Gmail integration is disabled in Offline build.")
    }

    fun handleNativeGmailSignInResult(
        emailConnector: EmailConnector,
        activity: Activity,
        data: Intent?,
        onAuthorized: () -> Unit,
        onError: (String) -> Unit
    ) = Unit
}
