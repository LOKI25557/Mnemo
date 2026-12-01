package com.mnemo.app.background.reminders

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.mnemo.app.background.workers.ReminderCheckWorker
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import com.mnemo.core.model.repository.ReminderRepository
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Manages the full reminder & commitment lifecycle with encrypted Room persistence
 * and WorkManager notification scheduling.
 */
class ReminderScheduler(
    private val context: Context? = null,
    private val reminderRepository: ReminderRepository
) {

    suspend fun createReminder(
        title: String,
        notes: String = "",
        dueAtMs: Long? = null,
        personName: String? = null,
        sourceMemoryId: String? = null
    ): ReminderItem {
        val now = System.currentTimeMillis()
        val item = ReminderItem(
            id = "rem_${UUID.randomUUID().toString().take(12)}",
            title = title.trim(),
            notes = notes.trim(),
            dueAt = dueAtMs,
            status = ReminderStatus.PENDING,
            sourceMemoryId = sourceMemoryId,
            personName = personName,
            createdAt = now,
            updatedAt = now
        )
        reminderRepository.insert(item)
        scheduleTriggerIfNeeded(item)
        return item
    }

    suspend fun approveCommitment(reminder: ReminderItem): ReminderItem {
        val approved = reminder.copy(
            status = ReminderStatus.PENDING,
            updatedAt = System.currentTimeMillis()
        )
        reminderRepository.update(approved)
        scheduleTriggerIfNeeded(approved)
        return approved
    }

    suspend fun completeReminder(id: String) {
        reminderRepository.updateStatus(id, ReminderStatus.COMPLETED)
    }

    suspend fun dismissReminder(id: String) {
        reminderRepository.updateStatus(id, ReminderStatus.DISMISSED)
    }

    suspend fun snoozeReminder(reminder: ReminderItem, delayMinutes: Long = 30): ReminderItem {
        val snoozed = reminder.copy(
            dueAt = System.currentTimeMillis() + delayMinutes * 60_000L,
            status = ReminderStatus.PENDING,
            updatedAt = System.currentTimeMillis()
        )
        reminderRepository.update(snoozed)
        scheduleTriggerIfNeeded(snoozed)
        return snoozed
    }

    private fun scheduleTriggerIfNeeded(item: ReminderItem) {
        val appContext = context ?: return
        val dueAt = item.dueAt ?: return
        val delayMs = (dueAt - System.currentTimeMillis()).coerceAtLeast(1_000L)
        try {
            val request = OneTimeWorkRequestBuilder<ReminderCheckWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                "reminder_${item.id}",
                ExistingWorkPolicy.REPLACE,
                request
            )
        } catch (_: Exception) {}
    }
}
