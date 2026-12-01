package com.mnemo.app.feature.gmail

import android.content.Context
import android.content.Intent
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.OfflineUnavailableEmailConnector
import com.mnemo.core.model.security.KeyStoreProvider

object FlavorEmailConnectorFactory {
    fun create(context: Context, keyStoreProvider: KeyStoreProvider): EmailConnector =
        OfflineUnavailableEmailConnector()

    fun getGmailClientId(emailConnector: EmailConnector): String = ""

    fun saveGmailClientId(emailConnector: EmailConnector, clientId: String) = Unit

    fun buildGmailSignInIntent(emailConnector: EmailConnector): Intent? = null
}
