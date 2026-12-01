package com.mnemo.app.background.workers

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mnemo.app.MainActivity
import com.mnemo.app.MnemoApplication
import com.mnemo.app.R
import com.mnemo.core.model.ReminderStatus

/**
 * Periodic worker that inspects due approved/pending reminders and delivers local notifications.
 */
class ReminderCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? MnemoApplication ?: return Result.success()
        val now = System.currentTimeMillis()
        return try {
            val due = app.container.reminderRepository.getAll()
                .filter { it.status == ReminderStatus.PENDING && it.dueAt != null && it.dueAt!! <= now }

            if (due.isNotEmpty()) {
                ensureChannel(applicationContext)
                for (reminder in due) {
                    postReminderNotification(applicationContext, reminder.id, reminder.title, reminder.notes)
                    app.container.reminderRepository.updateStatus(reminder.id, ReminderStatus.COMPLETED)
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val CHANNEL_ID = "mnemo_reminders"

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Mnemo Reminders",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "On-device personal reminders and commitment alerts"
                }
                manager.createNotificationChannel(channel)
            }
        }

        fun postReminderNotification(
            context: Context,
            reminderId: String,
            title: String,
            notes: String
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }

            ensureChannel(context)
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_route", "home")
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                reminderId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(notes.ifBlank { "Reminder from Mnemo" })
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            try {
                NotificationManagerCompat.from(context).notify(reminderId.hashCode(), notification)
            } catch (_: SecurityException) {}
        }
    }
}
