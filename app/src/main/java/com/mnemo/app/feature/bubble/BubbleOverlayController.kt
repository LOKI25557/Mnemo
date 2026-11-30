package com.mnemo.app.feature.bubble

import android.content.Context
import android.content.Intent
import android.os.Build
import com.mnemo.app.background.services.MnemoFloatingService
import kotlinx.coroutines.flow.StateFlow

/**
 * Interface for controlling the floating assistant overlay bubble lifecycle.
 * Assigned to Pravee (Android UI & Application Experience Lead).
 */
interface BubbleOverlayController {
    fun showOverlay(): Boolean
    fun hideOverlay()
    fun isOverlayVisible(): Boolean
    fun observeOverlayVisible(): StateFlow<Boolean>
}

/**
 * Concrete implementation coordinating between UI toggles, permissions, and [MnemoFloatingService].
 */
class DefaultBubbleOverlayController(
    private val context: Context,
    private val permissionManager: OverlayPermissionManager = OverlayPermissionManager(context)
) : BubbleOverlayController {

    override fun showOverlay(): Boolean {
        if (!permissionManager.hasOverlayPermission()) {
            return false
        }

        val serviceIntent = Intent(context, MnemoFloatingService::class.java).apply {
            action = MnemoFloatingService.ACTION_START
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
        return true
    }

    override fun hideOverlay() {
        MnemoFloatingService.stopService(context)
    }

    override fun isOverlayVisible(): Boolean {
        return MnemoFloatingService.isRunning.value
    }

    override fun observeOverlayVisible(): StateFlow<Boolean> {
        return MnemoFloatingService.isRunning
    }
}
