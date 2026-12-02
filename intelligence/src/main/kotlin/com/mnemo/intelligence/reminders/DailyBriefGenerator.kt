package com.mnemo.intelligence.reminders

import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.connector.NotificationsConnector
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.repository.ReminderRepository
import java.util.Calendar

data class DailyBrief(
    val generatedAtMs: Long,
    val todayEvents: List<MemoryItem>,
    val pendingReminders: List<ReminderItem>,
    val proposedCommitments: List<ReminderItem>,
    val recentMemories: List<MemoryItem>,
    val recentNotifications: List<MemoryItem>,
    val formattedSummary: String
)

/**
 * Generates an offline Smart Daily Brief combining today's calendar events,
 * pending reminders, unapproved commitment suggestions, and recent local activity.
 */
class DailyBriefGenerator(
    private val memoryRepository: MemoryRepository,
    private val reminderRepository: ReminderRepository,
    private val calendarConnector: CalendarConnector? = null,
    private val notificationsConnector: NotificationsConnector? = null,
    private val commitmentExtractor: CommitmentExtractor = CommitmentExtractor()
) {

    suspend fun generateBrief(nowMs: Long = System.currentTimeMillis()): DailyBrief {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val dayStart = cal.timeInMillis
        val dayEnd = dayStart + 24L * 60 * 60 * 1000 - 1

        val todayEvents = try {
            if (calendarConnector?.hasPermission() == true) {
                calendarConnector.getEvents(dayStart, dayEnd)
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }

        val recentMemories = memoryRepository.getAll(limit = 30)
        val liveMessages = try {
            if (notificationsConnector?.hasPermission() == true) {
                notificationsConnector.searchMessagesInRange("", dayStart, dayEnd)
                    .ifEmpty { notificationsConnector.getRecentMessages(limit = 10) }
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
        val storedMessages = recentMemories.filter { it.sourceType == DataSourceType.MESSAGE }.take(6)
        val recentNotifications = (liveMessages + storedMessages)
            .distinctBy { it.id }
            .sortedByDescending { it.timestamp }
            .take(10)

        // Propose any newly detected commitments without auto-confirming them
        commitmentExtractor.scanAndPropose(
            items = (recentMemories + recentNotifications).distinctBy { it.id },
            reminderRepository = reminderRepository,
            nowMs = nowMs
        )

        val allReminders = reminderRepository.getAll()
        val pending = allReminders.filter { it.status == ReminderStatus.PENDING }
        val proposed = allReminders.filter { it.status == ReminderStatus.PROPOSED }

        val summary = buildString {
            append("Smart Daily Brief\n\n")
            if (todayEvents.isNotEmpty()) {
                append("Today's Schedule (${todayEvents.size}):\n")
                todayEvents.take(4).forEach { ev -> append("• ${ev.title} (${ev.content.take(80)})\n") }
                append("\n")
            } else {
                append("Today's Schedule: No calendar events found or calendar permission not granted.\n\n")
            }

            if (pending.isNotEmpty()) {
                append("Active Reminders (${pending.size}):\n")
                pending.take(4).forEach { rem -> append("• ${rem.title}\n") }
                append("\n")
            }

            if (proposed.isNotEmpty()) {
                append("Suggested Commitments Awaiting Review (${proposed.size}):\n")
                proposed.take(3).forEach { prop -> append("• ${prop.title}\n") }
                append("\n")
            }

            if (recentNotifications.isNotEmpty()) {
                append("Recent Messages/Notifications (${recentNotifications.size}):\n")
                recentNotifications.take(3).forEach { msg -> append("• ${msg.title}: ${msg.content.take(70)}\n") }
            }
        }.trim()

        return DailyBrief(
            generatedAtMs = nowMs,
            todayEvents = todayEvents,
            pendingReminders = pending,
            proposedCommitments = proposed,
            recentMemories = recentMemories.take(5),
            recentNotifications = recentNotifications.take(5),
            formattedSummary = summary
        )
    }

    suspend fun generateAssistantResult(nowMs: Long = System.currentTimeMillis()): AssistantResult {
        val brief = generateBrief(nowMs)
        val combinedItems = (brief.todayEvents + brief.recentNotifications + brief.recentMemories)
            .distinctBy { it.id }
            .take(8)
        val sources = combinedItems.map {
            SourceReference(
                sourceType = it.sourceType,
                title = it.title,
                sourceUri = it.sourceUri ?: "memory://${it.id}",
                snippet = it.content.take(160)
            )
        }
        return AssistantResult.success(
            message = brief.formattedSummary,
            sources = sources,
            data = combinedItems
        )
    }
}
