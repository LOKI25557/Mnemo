package com.mnemo.app.feature.gmail

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.mnemo.app.MnemoApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles Google OAuth 2.0 redirect URI (`com.mnemo.app:/oauth2redirect`) cleanly.
 */
class GmailOAuthCallbackActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val app = application as? MnemoApplication
        val connector = app?.container?.emailConnector as? AndroidGmailConnector
        if (uri == null || connector == null) {
            finish()
            return
        }

        scope.launch {
            val ok = connector.oauthManager.handleAuthorizationRedirect(uri)
            Toast.makeText(
                this@GmailOAuthCallbackActivity,
                if (ok) "Gmail connected (read-only)" else "Gmail authorization not completed",
                Toast.LENGTH_SHORT
            ).show()
            finish()
        }
    }
}
