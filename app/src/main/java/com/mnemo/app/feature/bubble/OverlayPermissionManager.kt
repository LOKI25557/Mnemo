package com.mnemo.app.feature.bubble

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Manages SYSTEM_ALERT_WINDOW overlay permission checks and settings intent creation.
 * Follows modern Android 8.0+ overlay security guidelines.
 */
class OverlayPermissionManager(
    private val context: Context
) {

    /**
     * Checks if the application currently has permission to draw overlays above other apps.
     */
    fun hasOverlayPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    /**
     * Creates an explicit intent directing the user to the system overlay permission toggle for Mnemo.
     */
    fun createSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Launches the system overlay permission screen for Mnemo.
     */
    fun requestOverlayPermission(): Boolean {
        return try {
            context.startActivity(createSettingsIntent())
            true
        } catch (e: Exception) {
            // Fallback to general manage overlays screen if package URI is rejected
            try {
                val fallbackIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallbackIntent)
                true
            } catch (e2: Exception) {
                false
            }
        }
    }

    /**
     * Opens the Application Info screen in system settings.
     * Needed for Android 13+ devices when Restricted Settings block permissions
     * until the user taps the overflow menu (⋮) -> "Allow restricted settings".
     */
    fun openAppSettings(): Boolean {
        return try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }
}
