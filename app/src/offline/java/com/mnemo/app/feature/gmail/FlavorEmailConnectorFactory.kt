package com.mnemo.app.feature.gmail

import android.content.Context
import com.mnemo.core.model.connector.EmailConnector
import com.mnemo.core.model.connector.OfflineUnavailableEmailConnector
import com.mnemo.core.model.security.KeyStoreProvider

object FlavorEmailConnectorFactory {
    fun create(context: Context, keyStoreProvider: KeyStoreProvider): EmailConnector =
        OfflineUnavailableEmailConnector()
}
