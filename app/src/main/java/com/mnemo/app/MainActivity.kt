package com.mnemo.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.mnemo.app.navigation.MnemoNavHost
import com.mnemo.app.ui.theme.MnemoTheme

/**
 * Main application activity for Mnemo.
 *
 * Implements Pravee's presentation foundation (Android UI & Application Experience Lead).
 * Requests necessary runtime permissions on first launch for contacts, calls, calendar, and audio.
 */
class MainActivity : ComponentActivity() {

    // All permissions that Mnemo needs for full on-device assistant functionality
    private val requiredPermissions = buildList {
        add(Manifest.permission.READ_CONTACTS)
        add(Manifest.permission.READ_CALL_LOG)
        add(Manifest.permission.READ_CALENDAR)
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
            add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            // Permissions granted/denied — the app continues regardless.
            // Individual features show contextual messages when permissions are missing.
            android.util.Log.d("MnemoPermissions", "Permission results: $results")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Request all runtime permissions upfront so connectors work immediately
        requestPermissionsIfNeeded()

        setContent {
            MnemoTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MnemoNavHost()
                }
            }
        }
    }

    private fun requestPermissionsIfNeeded() {
        val needed = requiredPermissions.filter { permission ->
            checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }
}
