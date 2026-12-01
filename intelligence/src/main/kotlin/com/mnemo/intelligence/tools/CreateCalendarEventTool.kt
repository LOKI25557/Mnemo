package com.mnemo.intelligence.tools

import com.mnemo.core.model.AssistantError
import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.DataSourceType.CALENDAR
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.SourceReference
import com.mnemo.core.model.ToolParameter
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.tool.MnemoTool
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Tool for creating scheduled calendar events and recurring annual birthdays.
 * Always displays a clear confirmation preview unless [arguments]["confirmed"] == "true".
 */
class CreateCalendarEventTool(
    private val calendarConnector: CalendarConnector
) : MnemoTool {
    override val id: String = "tool.calendar.create"
    override val name: String = "Create Calendar Event"
    override val description: String = "Creates calendar events or recurring birthdays after user confirmation."
    override val parameters: List<ToolParameter> = listOf(
        ToolParameter(name = "query", type = "string", description = "Natural language event or birthday request"),
        ToolParameter(name = "title", type = "string", description = "Parsed event title", isRequired = false),
        ToolParameter(name = "confirmed", type = "string", description = "Whether the user approved insertion", isRequired = false)
    )

    private val dateTimeFmt = SimpleDateFormat("EEE, MMM d, yyyy 'at' h:mm a", Locale.getDefault())
    private val dateOnlyFmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())

    override suspend fun execute(arguments: Map<String, String>): AssistantResult {
        val raw = (arguments["query"] ?: arguments["title"] ?: "").trim()
        if (raw.isBlank()) {
            return AssistantResult.failure(
                message = "Tell me the event or birthday title and date, e.g. \"Add Mom's birthday on June 14\".",
                error = AssistantError.notFound("event", raw)
            )
        }

        val parsed = parseEventDraft(raw)
        val finalTitle = arguments["title"]?.takeIf { it.isNotBlank() } ?: parsed.title
        val confirmed = arguments["confirmed"]?.equals("true", ignoreCase = true) == true
        val startMs = arguments["startMs"]?.toLongOrNull() ?: parsed.startTimeMs
        val endMs = arguments["endMs"]?.toLongOrNull() ?: parsed.endTimeMs
        val isAllDay = arguments["allDay"]?.equals("true", ignoreCase = true) ?: parsed.isAllDay
        val rrule = arguments["rrule"] ?: parsed.rrule

        val timeSummary = if (isAllDay) {
            "All day on ${dateOnlyFmt.format(Date(startMs))}" +
                if (!rrule.isNullOrBlank()) " (Repeats yearly)" else ""
        } else {
            dateTimeFmt.format(Date(startMs))
        }

        if (!confirmed) {
            val draftItem = MemoryItem(
                id = "calendar_draft_${startMs}",
                sourceType = CALENDAR,
                title = finalTitle,
                content = "Preview: $finalTitle — $timeSummary",
                timestamp = startMs,
                sourceUri = "content://com.android.calendar/time/$startMs",
                metadata = buildMap {
                    put("draft", "true")
                    put("title", finalTitle)
                    put("startMs", startMs.toString())
                    put("endMs", endMs.toString())
                    put("allDay", isAllDay.toString())
                    if (!rrule.isNullOrBlank()) put("rrule", rrule)
                    put("rawQuery", raw)
                }
            )
            val permHint = if (calendarConnector.canWriteCalendar()) {
                "Tap confirm to save this event to your device Calendar."
            } else {
                "Calendar write access isn't granted yet — confirming will open Android Calendar pre-filled to save."
            }
            return AssistantResult.confirmationRequired(
                message = "Ready to create calendar event:\n• Title: $finalTitle\n• When: $timeSummary\n\n$permHint",
                sources = listOf(SourceReference(CALENDAR, finalTitle, draftItem.sourceUri, draftItem.content)),
                data = listOf(draftItem)
            )
        }

        val created = calendarConnector.createCalendarEvent(
            title = finalTitle,
            startTimeMs = startMs,
            endTimeMs = endMs,
            isAllDay = isAllDay,
            rrule = rrule
        )
        return if (created != null) {
            AssistantResult.success(
                message = "Calendar event saved: ${created.title} (${created.content})",
                sources = listOf(SourceReference(CALENDAR, created.title, created.sourceUri, created.content)),
                data = listOf(created)
            )
        } else {
            AssistantResult.failure(
                message = "Could not save calendar event '$finalTitle'. Ensure Calendar permissions or app access are enabled.",
                error = AssistantError.executionFailed("Calendar insert failed")
            )
        }
    }

    internal data class ParsedEventDraft(
        val title: String,
        val startTimeMs: Long,
        val endTimeMs: Long,
        val isAllDay: Boolean,
        val rrule: String?
    )

    internal fun parseEventDraft(raw: String, nowMs: Long = System.currentTimeMillis()): ParsedEventDraft {
        val lower = raw.lowercase(Locale.ROOT)
        val isBirthday = lower.contains("birthday") || lower.contains("bday")
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }

        // Parse explicit month & day like "June 14" / "14 June"
        val monthIndex = findMonthIndex(lower)
        val dayMatch = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\b""").find(lower)
        if (monthIndex != null && dayMatch != null) {
            val dayNum = dayMatch.groupValues[1].toIntOrNull()?.coerceIn(1, 31) ?: 1
            cal.set(Calendar.MONTH, monthIndex)
            cal.set(Calendar.DAY_OF_MONTH, dayNum)
            if (cal.timeInMillis < nowMs - 24L * 3600_000L) {
                cal.add(Calendar.YEAR, 1)
            }
        } else if (lower.contains("tomorrow")) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }

        // Parse time e.g. "4pm", "4:30 pm", "16:00"
        val timeMatch = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""", RegexOption.IGNORE_CASE)
            .findAll(lower)
            .firstOrNull { m -> m.groupValues[3].isNotBlank() || lower.contains(":") }

        val isAllDay = isBirthday || timeMatch == null
        if (isAllDay) {
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
        } else if (timeMatch != null) {
            var hour = timeMatch.groupValues[1].toIntOrNull() ?: 9
            val minute = timeMatch.groupValues[2].toIntOrNull() ?: 0
            val ampm = timeMatch.groupValues[3].lowercase(Locale.ROOT)
            if (ampm == "pm" && hour < 12) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
            cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
        }

        val cleanedTitle = cleanEventTitle(raw)
        val startMs = cal.timeInMillis
        val endMs = if (isAllDay) startMs + 24L * 3600_000L else startMs + 3600_000L

        return ParsedEventDraft(
            title = cleanedTitle,
            startTimeMs = startMs,
            endTimeMs = endMs,
            isAllDay = isAllDay,
            rrule = if (isBirthday) "FREQ=YEARLY" else null
        )
    }

    private fun cleanEventTitle(raw: String): String {
        var s = raw.trim().trimEnd('.', '!', '?')
        val prefixes = listOf(
            "add to calendar ", "add to my calendar ", "create calendar event ",
            "create an event ", "create event ", "schedule a ", "schedule an ",
            "schedule ", "add event ", "add birthday ", "add ", "save ", "remind me to ", "remind me about "
        )
        val lower = s.lowercase(Locale.ROOT)
        for (p in prefixes) {
            if (lower.startsWith(p)) {
                s = s.substring(p.length).trim()
                break
            }
        }
        // Strip trailing "on June 14", "tomorrow at 4pm", "at 10am"
        s = s.replace(Regex("""\s+(?:on|for|at|tomorrow|today)\s+.*$""", RegexOption.IGNORE_CASE), "").trim()
        return s.ifBlank { "Scheduled Event" }
    }

    private fun findMonthIndex(lower: String): Int? {
        val months = listOf(
            "january" to Calendar.JANUARY, "jan" to Calendar.JANUARY,
            "february" to Calendar.FEBRUARY, "feb" to Calendar.FEBRUARY,
            "march" to Calendar.MARCH, "mar" to Calendar.MARCH,
            "april" to Calendar.APRIL, "apr" to Calendar.APRIL,
            "may" to Calendar.MAY,
            "june" to Calendar.JUNE, "jun" to Calendar.JUNE,
            "july" to Calendar.JULY, "jul" to Calendar.JULY,
            "august" to Calendar.AUGUST, "aug" to Calendar.AUGUST,
            "september" to Calendar.SEPTEMBER, "sep" to Calendar.SEPTEMBER, "sept" to Calendar.SEPTEMBER,
            "october" to Calendar.OCTOBER, "oct" to Calendar.OCTOBER,
            "november" to Calendar.NOVEMBER, "nov" to Calendar.NOVEMBER,
            "december" to Calendar.DECEMBER, "dec" to Calendar.DECEMBER
        )
        return months.firstOrNull { (name, _) -> Regex("""\b$name\b""").containsMatchIn(lower) }?.second
    }
}
