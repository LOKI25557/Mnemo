package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.tool.MnemoTool
import com.mnemo.intelligence.context.RelativeDateParser
import java.util.Calendar

/**
 * Tool for fetching calendar events and birthdays from the local calendar provider.
 * Supports relative date queries ("today", "tomorrow", "this week", "last month", "next month") and birthdays.
 */
class UpcomingEventsTool(
    private val calendarConnector: CalendarConnector,
    private val dateParser: RelativeDateParser = RelativeDateParser()
) : MnemoTool {
    override val id: String = "tool.calendar.events"
    override val name: String = "Upcoming Events"
    override val description: String = "Retrieves scheduled events and birthdays from the device calendar."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "range", type = "string", description = "Time range (today, tomorrow, week, last month, this month, upcoming)", isRequired = false),
        ToolParameter(name = "rawQuery", type = "string", description = "Original user query", isRequired = false)
    )

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        if (!calendarConnector.hasPermission()) {
            return AssistantResult.failure(
                message = "Calendar permission is required to read your schedule. Please grant Calendar permission to view meetings.",
                error = AssistantError.permissionDenied("android.permission.READ_CALENDAR", "Calendar permission missing")
            )
        }

        val range = arguments["range"]?.lowercase() ?: "upcoming"
        val rawQuery = arguments["rawQuery"]?.lowercase() ?: range

        if (rawQuery.contains("birthday") || rawQuery.contains("bday")) {
            val cal = Calendar.getInstance()
            val start = cal.timeInMillis - 7L * 24 * 3600_000L
            val end = cal.timeInMillis + 365L * 24 * 3600_000L
            val events = calendarConnector.getEvents(start, end)
                .filter { it.title.contains("birthday", ignoreCase = true) || it.content.contains("birthday", ignoreCase = true) }
            if (events.isEmpty()) {
                return AssistantResult.success(
                    message = "No upcoming birthdays were found on your synced device calendar.",
                    sources = emptyList()
                )
            }
            val sources = events.map { SourceReference(DataSourceType.CALENDAR, it.title, it.sourceUri, it.content) }
            val summary = buildString {
                append("Found ${events.size} birthday(s):\n\n")
                events.forEachIndexed { idx, ev -> append("${idx + 1}. ${ev.title} — ${ev.content}\n") }
            }.trim()
            return AssistantResult.success(message = summary, sources = sources, data = events)
        }

        val parsedRange = dateParser.extractDateRange(rawQuery)
        val (startTime, endTime, label) = if (parsedRange != null) {
            Triple(parsedRange.startMs, parsedRange.endMs, parsedRange.label)
        } else {
            calculateTimeWindow(range)
        }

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
