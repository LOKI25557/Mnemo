package com.mnemo.app.background.services

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.mnemo.app.MnemoApplication
import com.mnemo.connectors.notifications.AndroidNotificationConnector

/**
 * On-device notification listener service for Mnemo.
 * Only active when the user explicitly grants Notification Access in system settings.
 * Operates strictly locally with zero network transmission.
 */
class MnemoNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return

        val pkg = sbn.packageName ?: return
        // Do not record self notifications or empty system alerts
        if (pkg == packageName) return
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim() ?: ""
        val subText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""
        val bodyText = bigText.ifBlank { subText }

        if (title.isBlank() && bodyText.isBlank()) return

        val fullContent = if (title.isNotBlank() && bodyText.isNotBlank()) {
            "$title: $bodyText"
        } else {
            title.ifBlank { bodyText }
        }

        val appLabel = try {
            val appInfo = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            pkg
        }

        val app = applicationContext as? MnemoApplication ?: return
        val connector = app.container.notificationsConnector as? AndroidNotificationConnector ?: return

        connector.recordNotification(
            id = "${sbn.id}_${sbn.postTime}",
            sender = title.ifBlank { appLabel },
            text = fullContent,
            pkg = pkg,
            timestampMs = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis(),
            appLabel = appLabel
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // Handled when user clears notifications
    }
}
