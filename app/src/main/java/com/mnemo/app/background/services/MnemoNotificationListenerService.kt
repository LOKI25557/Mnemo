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

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim() ?: ""

        if (title.isBlank() && text.isBlank()) return

        val fullContent = if (title.isNotBlank() && text.isNotBlank()) {
            "$title: $text"
        } else {
            title.ifBlank { text }
        }

        val app = applicationContext as? MnemoApplication ?: return
        val connector = app.container.notificationsConnector as? AndroidNotificationConnector ?: return

        connector.recordNotification(
            id = "${pkg}_${sbn.id}_${sbn.postTime}",
            sender = title.ifBlank { pkg },
            text = fullContent,
            pkg = pkg
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // Handled when user clears notifications
    }
}
