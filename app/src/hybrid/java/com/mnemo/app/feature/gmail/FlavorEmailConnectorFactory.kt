package com.mnemo.app.feature.gmail

import android.content.Context
import android.content.Intent
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.security.KeyStoreProvider

object FlavorEmailConnectorFactory {
    fun create(context: Context, keyStoreProvider: KeyStoreProvider): EmailConnector =
        AndroidGmailConnector(context, GmailOAuthManager(context, keyStoreProvider))

    fun getGmailClientId(emailConnector: EmailConnector): String =
        (emailConnector as? AndroidGmailConnector)?.oauthManager?.getClientId().orEmpty()

    fun saveGmailClientId(emailConnector: EmailConnector, clientId: String) {
        (emailConnector as? AndroidGmailConnector)?.oauthManager?.saveClientId(clientId)
    }

    fun buildGmailSignInIntent(emailConnector: EmailConnector): Intent? =
        (emailConnector as? AndroidGmailConnector)?.oauthManager?.buildAuthorizationIntent()
}
