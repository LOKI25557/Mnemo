package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.tool.MnemoTool
import java.util.Calendar

/**
 * Tool for fetching calendar events from the local calendar provider.
 * Supports relative date queries such as "today", "tomorrow", "this week", or "upcoming".
 */
class UpcomingEventsTool(
    private val calendarConnector: CalendarConnector
) : MnemoTool {
    override val id: String = "tool.calendar.events"
    override val name: String = "Upcoming Events"
    override val description: String = "Retrieves scheduled events from the device calendar."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "range", type = "string", description = "Time range (today, tomorrow, week, upcoming)", isRequired = false)
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        if (!calendarConnector.hasPermission()) {
            return AssistantResult.failure(
                message = "Calendar permission is required to read your schedule. Please grant Calendar permission to view meetings.",
                error = AssistantError.permissionDenied("android.permission.READ_CALENDAR", "Calendar permission missing")
            )
        }

        val range = arguments["range"]?.lowercase() ?: "upcoming"
        val (startTime, endTime, label) = calculateTimeWindow(range)

        val events = calendarConnector.getEvents(startTime, endTime)

        if (events.isEmpty()) {
            return AssistantResult.success(
                message = "You have no events scheduled for $label.",
                sources = emptyList()
            )
        }

        val sources = events.map {
            SourceReference(
                sourceType = DataSourceType.CALENDAR,
                title = it.title,
                sourceUri = it.sourceUri,
                snippet = it.content
            )
        }

        val summary = buildString {
            append("Found ${events.size} event(s) for $label:\n\n")
            events.forEachIndexed { index, event ->
                append("${index + 1}. ${event.title}\n   ${event.content}\n")
            }
        }.trim()

        return AssistantResult.success(
            message = summary,
            sources = sources,
            data = events
        )
    }

    private fun calculateTimeWindow(range: String): Triple<Long, Long, String> {
        val cal = Calendar.getInstance()

        return when (range) {
            "tomorrow" -> {
                cal.add(Calendar.DAY_OF_YEAR, 1)
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                val start = cal.timeInMillis

                cal.set(Calendar.HOUR_OF_DAY, 23)
                cal.set(Calendar.MINUTE, 59)
                cal.set(Calendar.SECOND, 59)
                cal.set(Calendar.MILLISECOND, 999)
                val end = cal.timeInMillis

                Triple(start, end, "tomorrow")
            }
            "today" -> {
                cal.set(Calendar.HOUR_OF_DAY, 0)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                val start = cal.timeInMillis

                cal.set(Calendar.HOUR_OF_DAY, 23)
                cal.set(Calendar.MINUTE, 59)
                cal.set(Calendar.SECOND, 59)
                cal.set(Calendar.MILLISECOND, 999)
                val end = cal.timeInMillis

                Triple(start, end, "today")
            }
            "week" -> {
                val start = System.currentTimeMillis()
                cal.add(Calendar.DAY_OF_YEAR, 7)
                cal.set(Calendar.HOUR_OF_DAY, 23)
                cal.set(Calendar.MINUTE, 59)
                cal.set(Calendar.SECOND, 59)
                val end = cal.timeInMillis

                Triple(start, end, "this week")
            }
            else -> {
                // Default upcoming: from now to next 7 days
                val start = System.currentTimeMillis()
                cal.add(Calendar.DAY_OF_YEAR, 7)
                val end = cal.timeInMillis
                Triple(start, end, "upcoming schedule")
            }
        }
    }
}
