package com.mnemo.intelligence.context

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class ResolvedDateRange(
    val startMs: Long,
    val endMs: Long,
    val label: String
)

/**
 * Deterministic relative-date parser resolving natural phrases ("today", "yesterday",
 * "last week", "next week", "next Friday", "last 7 days") against an injectable reference time.
 */
class RelativeDateParser(
    private val timeZone: TimeZone = TimeZone.getDefault()
) {
    private val dayMs = 24L * 60 * 60 * 1000

    fun extractDateRange(
        query: String,
        nowMs: Long = System.currentTimeMillis()
    ): ResolvedDateRange? {
        val lower = query.lowercase(Locale.ROOT)
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        val todayStart = startOfDay(cal)

        Regex("\\b(?:last|past)\\s+(\\d{1,3})\\s+days?\\b").find(lower)?.let { match ->
            val days = match.groupValues[1].toIntOrNull()?.coerceIn(1, 365) ?: return@let
            return ResolvedDateRange(
                startMs = todayStart - days * dayMs,
                endMs = todayStart + dayMs - 1,
                label = "last $days days"
            )
        }

        Regex("\\bnext\\s+(\\d{1,3})\\s+days?\\b").find(lower)?.let { match ->
            val days = match.groupValues[1].toIntOrNull()?.coerceIn(1, 365) ?: return@let
            return ResolvedDateRange(
                startMs = todayStart,
                endMs = todayStart + (days + 1) * dayMs - 1,
                label = "next $days days"
            )
        }

        return when {
            lower.contains("yesterday") -> ResolvedDateRange(
                startMs = todayStart - dayMs,
                endMs = todayStart - 1,
                label = "yesterday"
            )
            lower.contains("today") || lower.contains("tonight") || lower.contains("this evening") -> ResolvedDateRange(
                startMs = todayStart,
                endMs = todayStart + dayMs - 1,
                label = "today"
            )
            lower.contains("tomorrow") -> ResolvedDateRange(
                startMs = todayStart + dayMs,
                endMs = todayStart + 2 * dayMs - 1,
                label = "tomorrow"
            )
            lower.contains("this week") -> {
                val weekStart = startOfWeek(cal)
                ResolvedDateRange(weekStart, weekStart + 7 * dayMs - 1, "this week")
            }
            lower.contains("last week") -> {
                val weekStart = startOfWeek(cal) - 7 * dayMs
                ResolvedDateRange(weekStart, weekStart + 7 * dayMs - 1, "last week")
            }
            lower.contains("next week") -> {
                val weekStart = startOfWeek(cal) + 7 * dayMs
                ResolvedDateRange(weekStart, weekStart + 7 * dayMs - 1, "next week")
            }
            lower.contains("last month") || lower.contains("previous month") -> monthRange(cal, monthOffset = -1, label = "last month")
            lower.contains("this month") -> monthRange(cal, monthOffset = 0, label = "this month")
            lower.contains("next month") -> monthRange(cal, monthOffset = 1, label = "next month")
            else -> parseNextWeekday(lower, todayStart)
        }
    }

    private fun monthRange(reference: Calendar, monthOffset: Int, label: String): ResolvedDateRange {
        val c = reference.clone() as Calendar
        c.set(Calendar.DAY_OF_MONTH, 1)
        c.add(Calendar.MONTH, monthOffset)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val startMs = c.timeInMillis

        c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH))
        c.set(Calendar.HOUR_OF_DAY, 23)
        c.set(Calendar.MINUTE, 59)
        c.set(Calendar.SECOND, 59)
        c.set(Calendar.MILLISECOND, 999)
        val endMs = c.timeInMillis
        return ResolvedDateRange(startMs = startMs, endMs = endMs, label = label)
    }

    private fun parseNextWeekday(lower: String, todayStart: Long): ResolvedDateRange? {
        val weekdays = mapOf(
            "sunday" to Calendar.SUNDAY,
            "monday" to Calendar.MONDAY,
            "tuesday" to Calendar.TUESDAY,
            "wednesday" to Calendar.WEDNESDAY,
            "thursday" to Calendar.THURSDAY,
            "friday" to Calendar.FRIDAY,
            "saturday" to Calendar.SATURDAY
        )

        for ((name, targetDay) in weekdays) {
            val isNext = lower.contains("next $name")
            val isOnDay = lower.contains("this $name") || Regex("\\bon\\s+$name\\b").containsMatchIn(lower)
            if (!isNext && !isOnDay) continue

            val c = Calendar.getInstance(timeZone).apply { timeInMillis = todayStart }
            val currentDay = c.get(Calendar.DAY_OF_WEEK)
            var diff = (targetDay - currentDay + 7) % 7
            if (isNext && diff == 0) diff = 7
            if (!isNext && diff == 0 && lower.contains("this $name")) diff = 0
            val targetStart = todayStart + diff * dayMs
            return ResolvedDateRange(
                startMs = targetStart,
                endMs = targetStart + dayMs - 1,
                label = if (isNext) "next $name" else name
            )
        }
        return null
    }

    private fun startOfDay(reference: Calendar): Long {
        val c = reference.clone() as Calendar
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    private fun startOfWeek(reference: Calendar): Long {
        val c = reference.clone() as Calendar
        c.timeInMillis = startOfDay(c)
        c.firstDayOfWeek = Calendar.MONDAY
        val dow = c.get(Calendar.DAY_OF_WEEK)
        val delta = (dow - Calendar.MONDAY + 7) % 7
        c.add(Calendar.DAY_OF_YEAR, -delta)
        return c.timeInMillis
    }
}
