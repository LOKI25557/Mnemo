package com.mnemo.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.mnemo.app.background.ingestion.SharedImportRequest
import com.mnemo.app.navigation.MnemoNavHost
import com.mnemo.app.ui.components.ObsidianFacetLogo
import com.mnemo.app.ui.theme.MnemoTheme
import com.mnemo.core.security.MnemoBiometricManager
import kotlinx.coroutines.launch

/**
 * Main application activity supporting edge-to-edge Obsidian Material 3 UI,
 * real AndroidX BiometricPrompt lock verification, Share-to-Mnemo intake,
 * and just-in-time runtime permissions (without upfront permission flooding).
 */
class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val launchStartNanos = System.nanoTime()
        val launchStartWall = System.currentTimeMillis()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = applicationContext as MnemoApplication
        (app.container.biometricAuthManager as? MnemoBiometricManager)?.attachActivity(this)
        handleIncomingIntent(intent)
        app.container.observabilityManager.recordEvent(
            operationName = "APP_LAUNCH",
            eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
            startedAtWallMs = launchStartWall,
            durationMs = ((System.nanoTime() - launchStartNanos) / 1_000_000L).coerceAtLeast(1L),
            success = true,
            httpStatus = null,
            errorCategory = "NONE"
        )

        setContent {
            val prefsState by app.container.appPreferencesManager.state.collectAsState()
            var isUnlocked by remember { mutableStateOf(!prefsState.isBiometricLockEnabled) }
            val scope = rememberCoroutineScope()

            LaunchedEffect(prefsState.flagSecureEnabled) {
                if (prefsState.flagSecureEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            LaunchedEffect(prefsState.isBiometricLockEnabled) {
                if (prefsState.isBiometricLockEnabled && !isUnlocked) {
                    val manager = app.container.biometricAuthManager as? MnemoBiometricManager
                    isUnlocked = manager?.authenticateWithActivity(
                        activity = this@MainActivity,
                        title = "Unlock Mnemo",
                        subtitle = "Verify identity to access encrypted personal memory"
                    ) ?: true
                } else if (!prefsState.isBiometricLockEnabled) {
                    isUnlocked = true
                }
            }

            MnemoTheme(
                darkTheme = prefsState.preferDarkTheme,
                followSystemTheme = prefsState.followSystemTheme
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (isUnlocked) {
                        MnemoNavHost()
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ObsidianFacetLogo(size = 84.dp)
                            Spacer(modifier = Modifier.height(24.dp))
                            Text(
                                text = "Mnemo Vault Locked",
                                style = MaterialTheme.typography.headlineMedium
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Your personal memory is protected with Keystore encryption.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Button(
                                onClick = {
                                    scope.launch {
                                        val manager = app.container.biometricAuthManager as? MnemoBiometricManager
                                        isUnlocked = manager?.authenticateWithActivity(
                                            activity = this@MainActivity,
                                            title = "Unlock Mnemo",
                                            subtitle = "Verify identity to access encrypted personal memory"
                                        ) ?: true
                                    }
                                }
                            ) {
                                Text("Unlock with Biometrics")
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val app = applicationContext as? MnemoApplication ?: return
        app.container.observabilityManager.startForegroundHeartbeat()
    }

    override fun onResume() {
        super.onResume()
        val app = applicationContext as? MnemoApplication ?: return
        (app.container.biometricAuthManager as? MnemoBiometricManager)?.attachActivity(this)
        app.container.vaultLockManager.evaluateAutoLock()
    }

    override fun onStop() {
        super.onStop()
        val app = applicationContext as? MnemoApplication ?: return
        app.container.observabilityManager.stopForegroundHeartbeat()
        app.container.vaultLockManager.onAppBackgrounded()
        if (!isChangingConfigurations) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
                runCatching { app.container.voiceManager.stopAll() }
                runCatching { app.container.conversationalAgentBridge.endSession() }
            }
        }
    }

    override fun onDestroy() {
        val app = applicationContext as? MnemoApplication
        if (app != null && !isChangingConfigurations) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main.immediate).launch {
                runCatching { app.container.voiceManager.stopAll() }
                runCatching { app.container.conversationalAgentBridge.endSession() }
            }
        }
        super.onDestroy()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        val app = applicationContext as? MnemoApplication ?: return
        app.container.vaultLockManager.recordUserActivity()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val action = intent?.action ?: return
        val app = applicationContext as? MnemoApplication ?: return
        when (action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)
                val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: "Shared WhatsApp Chat"
                if (streamUri != null || !extraText.isNullOrBlank()) {
                    app.container.sharedImportCoordinator.enqueue(
                        SharedImportRequest(uri = streamUri, rawText = extraText, titleHint = subject)
                    )
                }
            }
            Intent.ACTION_VIEW -> {
                val uri = intent.data
                if (uri != null) {
                    app.container.sharedImportCoordinator.enqueue(
                        SharedImportRequest(uri = uri, titleHint = uri.lastPathSegment ?: "Shared File")
                    )
                }
            }
        }
    }
}
