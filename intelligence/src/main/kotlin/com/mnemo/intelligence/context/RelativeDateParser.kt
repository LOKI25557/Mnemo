package com.mnemo.intelligence.context

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class ResolvedDateRange(
    val startMs: Long,
    val endMs: Long,
    val label: String,
    val isAmbiguous: Boolean = false
)

/**
 * On-device natural-language historical date & range parser resolving:
 * - Relative keywords ("today", "yesterday", "last week", "last month", "last 7 days")
 * - Spoken/written offsets ("three months ago", "2 weeks ago", "10 days ago", "1 year ago")
 * - Exact calendar dates ("December 2", "November 20, 2025", "20 Nov", "2025-12-02")
 * - Date ranges ("between November 1 and November 10", "from Dec 1 to Dec 5")
 * - Month and year queries ("in November", "in 2025")
 * Preserves the user's local calendar dates while returning UTC epoch millisecond bounds.
 */
class RelativeDateParser(
    private val timeZone: TimeZone = TimeZone.getDefault()
) {
    private val dayMs = 24L * 60L * 60L * 1000L

    fun extractDateRange(
        query: String,
        nowMs: Long = System.currentTimeMillis()
    ): ResolvedDateRange? {
        val lower = normalizeNumberWords(query.lowercase(Locale.ROOT))
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        val todayStart = startOfDay(cal)

        // 1. Explicit date range: "between Month D [YYYY] and Month D [YYYY]" or "from ... to ..."
        parseExplicitDateRange(lower, cal)?.let { return it }

        // 2. ISO date YYYY-MM-DD
        Regex("""\b(20\d{2})-(\d{1,2})-(\d{1,2})\b""").find(lower)?.let { match ->
            val yr = match.groupValues[1].toIntOrNull() ?: return@let
            val mo = (match.groupValues[2].toIntOrNull() ?: return@let) - 1
            val dy = match.groupValues[3].toIntOrNull() ?: return@let
            return singleCalendarDay(yr, mo, dy, "${match.groupValues[1]}-${match.groupValues[2]}-${match.groupValues[3]}")
        }

        // 3. Relative N units ago ("three months ago", "2 weeks ago", "10 days ago", "1 year ago")
        Regex("""\b(\d{1,3})\s+months?\s+ago\b""").find(lower)?.let { match ->
            val n = match.groupValues[1].toIntOrNull()?.coerceIn(1, 60) ?: return@let
            return monthRange(cal, monthOffset = -n, label = "$n month(s) ago")
        }
        Regex("""\b(\d{1,3})\s+weeks?\s+ago\b""").find(lower)?.let { match ->
            val n = match.groupValues[1].toIntOrNull()?.coerceIn(1, 104) ?: return@let
            val weekStart = startOfWeek(cal) - n * 7L * dayMs
            return ResolvedDateRange(weekStart, weekStart + 7L * dayMs - 1L, "$n week(s) ago")
        }
        Regex("""\b(\d{1,3})\s+days?\s+ago\b""").find(lower)?.let { match ->
            val n = match.groupValues[1].toIntOrNull()?.coerceIn(1, 3650) ?: return@let
            val targetStart = todayStart - n * dayMs
            return ResolvedDateRange(targetStart, targetStart + dayMs - 1L, "$n day(s) ago")
        }
        Regex("""\b(\d{1,2})\s+years?\s+ago\b""").find(lower)?.let { match ->
            val n = match.groupValues[1].toIntOrNull()?.coerceIn(1, 20) ?: return@let
            val yr = cal.get(Calendar.YEAR) - n
            return yearRange(yr, "$n year(s) ago")
        }

        Regex("""\b(?:last|past)\s+(\d{1,3})\s+days?\b""").find(lower)?.let { match ->
            val days = match.groupValues[1].toIntOrNull()?.coerceIn(1, 365) ?: return@let
            return ResolvedDateRange(
                startMs = todayStart - days * dayMs,
                endMs = todayStart + dayMs - 1,
                label = "last $days days"
            )
        }

        Regex("""\bnext\s+(\d{1,3})\s+days?\b""").find(lower)?.let { match ->
            val days = match.groupValues[1].toIntOrNull()?.coerceIn(1, 365) ?: return@let
            return ResolvedDateRange(
                startMs = todayStart,
                endMs = todayStart + (days + 1) * dayMs - 1,
                label = "next $days days"
            )
        }

        // 4. Relative day / week / month phrases
        when {
            lower.contains("yesterday") -> return ResolvedDateRange(todayStart - dayMs, todayStart - 1, "yesterday")
            lower.contains("today") || lower.contains("tonight") || lower.contains("this evening") ->
                return ResolvedDateRange(todayStart, todayStart + dayMs - 1, "today")
            lower.contains("tomorrow") ->
                return ResolvedDateRange(todayStart + dayMs, todayStart + 2 * dayMs - 1, "tomorrow")
            lower.contains("this week") -> {
                val weekStart = startOfWeek(cal)
                return ResolvedDateRange(weekStart, weekStart + 7 * dayMs - 1, "this week")
            }
            lower.contains("last week") -> {
                val weekStart = startOfWeek(cal) - 7 * dayMs
                return ResolvedDateRange(weekStart, weekStart + 7 * dayMs - 1, "last week")
            }
            lower.contains("next week") -> {
                val weekStart = startOfWeek(cal) + 7 * dayMs
                return ResolvedDateRange(weekStart, weekStart + 7 * dayMs - 1, "next week")
            }
            lower.contains("last month") || lower.contains("previous month") ->
                return monthRange(cal, monthOffset = -1, label = "last month")
            lower.contains("this month") ->
                return monthRange(cal, monthOffset = 0, label = "this month")
            lower.contains("next month") ->
                return monthRange(cal, monthOffset = 1, label = "next month")
            lower.contains("last year") ->
                return yearRange(cal.get(Calendar.YEAR) - 1, "last year")
            lower.contains("this year") ->
                return yearRange(cal.get(Calendar.YEAR), "this year")
        }

        // 5. Named month + day ("December 2", "November 20, 2025", "20 November")
        parseNamedMonthAndDay(lower, cal)?.let { return it }

        // 6. Named weekday ("next Monday", "on Friday")
        parseNextWeekday(lower, todayStart)?.let { return it }

        // 7. Standalone month ("in November", "from October")
        parseStandaloneMonth(lower, cal)?.let { return it }

        // 8. Standalone year ("in 2025", "from 2024")
        Regex("""\b(?:in|from|year)\s+(20\d{2})\b""").find(lower)?.let { match ->
            val yr = match.groupValues[1].toIntOrNull() ?: return@let
            return yearRange(yr, "$yr")
        }

        return null
    }

    private fun parseExplicitDateRange(lower: String, reference: Calendar): ResolvedDateRange? {
        val monthAlt = MONTH_REGEX_ALT
        val rangeRegex = Regex(
            """\b(?:between|from)\s+($monthAlt)\s+(\d{1,2})(?:st|nd|rd|th)?(?:\s*,?\s*(20\d{2}))?\s+(?:and|to|-)\s+(?:($monthAlt)\s+)?(\d{1,2})(?:st|nd|rd|th)?(?:\s*,?\s*(20\d{2}))?\b"""
        )
        val m = rangeRegex.find(lower) ?: return null
        val m1 = MONTH_LOOKUP[m.groupValues[1]] ?: return null
        val d1 = m.groupValues[2].toIntOrNull() ?: return null
        val y1Explicit = m.groupValues[3].toIntOrNull()
        val m2Str = m.groupValues[4].takeIf { it.isNotBlank() } ?: m.groupValues[1]
        val m2 = MONTH_LOOKUP[m2Str] ?: return null
        val d2 = m.groupValues[5].toIntOrNull() ?: return null
        val y2Explicit = m.groupValues[6].toIntOrNull()

        val curYear = reference.get(Calendar.YEAR)
        val curMonth = reference.get(Calendar.MONTH)
        val y1 = y1Explicit ?: y2Explicit ?: if (m1 > curMonth) curYear - 1 else curYear
        val y2 = y2Explicit ?: y1

        val start = singleCalendarDay(y1, m1, d1, "") ?: return null
        val end = singleCalendarDay(y2, m2, d2, "") ?: return null
        val lo = minOf(start.startMs, end.startMs)
        val hi = maxOf(start.endMs, end.endMs)
        return ResolvedDateRange(
            startMs = lo,
            endMs = hi,
            label = "${m.groupValues[1]} $d1 to $m2Str $d2",
            isAmbiguous = (y1Explicit == null && y2Explicit == null)
        )
    }

    private fun parseNamedMonthAndDay(lower: String, reference: Calendar): ResolvedDateRange? {
        val monthAlt = MONTH_REGEX_ALT
        val monthFirst = Regex("""\b($monthAlt)\s+(\d{1,2})(?:st|nd|rd|th)?(?:\s*,?\s*(20\d{2}))?\b""").find(lower)
        val dayFirst = if (monthFirst == null) {
            Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+($monthAlt)(?:\s*,?\s*(20\d{2}))?\b""").find(lower)
        } else null

        val mStr: String
        val dayNum: Int
        val yearExplicit: Int?
        if (monthFirst != null) {
            mStr = monthFirst.groupValues[1]
            dayNum = monthFirst.groupValues[2].toIntOrNull() ?: return null
            yearExplicit = monthFirst.groupValues[3].toIntOrNull()
        } else if (dayFirst != null) {
            dayNum = dayFirst.groupValues[1].toIntOrNull() ?: return null
            mStr = dayFirst.groupValues[2]
            yearExplicit = dayFirst.groupValues[3].toIntOrNull()
        } else {
            return null
        }

        val monthIdx = MONTH_LOOKUP[mStr] ?: return null
        val curYear = reference.get(Calendar.YEAR)
        val curMonth = reference.get(Calendar.MONTH)
        val curDay = reference.get(Calendar.DAY_OF_MONTH)
        val resolvedYear = yearExplicit ?: if (monthIdx > curMonth || (monthIdx == curMonth && dayNum > curDay)) {
            curYear - 1
        } else {
            curYear
        }
        return singleCalendarDay(
            year = resolvedYear,
            monthZeroBased = monthIdx,
            dayOfMonth = dayNum,
            label = "$mStr $dayNum, $resolvedYear",
            isAmbiguous = (yearExplicit == null)
        )
    }

    private fun parseStandaloneMonth(lower: String, reference: Calendar): ResolvedDateRange? {
        val monthAlt = MONTH_REGEX_ALT
        val m = Regex("""\b(?:in|from|during|for)\s+($monthAlt)(?:\s+(20\d{2}))?\b""").find(lower) ?: return null
        val monthIdx = MONTH_LOOKUP[m.groupValues[1]] ?: return null
        val explicitYear = m.groupValues[2].toIntOrNull()
        val curYear = reference.get(Calendar.YEAR)
        val curMonth = reference.get(Calendar.MONTH)
        val resolvedYear = explicitYear ?: if (monthIdx > curMonth) curYear - 1 else curYear

        val c = Calendar.getInstance(timeZone).apply {
            clear()
            set(resolvedYear, monthIdx, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = c.timeInMillis
        c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH))
        c.set(Calendar.HOUR_OF_DAY, 23)
        c.set(Calendar.MINUTE, 59)
        c.set(Calendar.SECOND, 59)
        c.set(Calendar.MILLISECOND, 999)
        return ResolvedDateRange(
            startMs = startMs,
            endMs = c.timeInMillis,
            label = "${m.groupValues[1]} $resolvedYear",
            isAmbiguous = (explicitYear == null)
        )
    }

    private fun singleCalendarDay(
        year: Int,
        monthZeroBased: Int,
        dayOfMonth: Int,
        label: String,
        isAmbiguous: Boolean = false
    ): ResolvedDateRange? {
        if (monthZeroBased !in 0..11 || dayOfMonth !in 1..31) return null
        val c = Calendar.getInstance(timeZone).apply {
            isLenient = false
            clear()
            set(year, monthZeroBased, dayOfMonth, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return runCatching {
            val startMs = c.timeInMillis
            c.set(Calendar.HOUR_OF_DAY, 23)
            c.set(Calendar.MINUTE, 59)
            c.set(Calendar.SECOND, 59)
            c.set(Calendar.MILLISECOND, 999)
            val endMs = c.timeInMillis
            ResolvedDateRange(startMs = startMs, endMs = endMs, label = label, isAmbiguous = isAmbiguous)
        }.getOrNull()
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

    private fun yearRange(year: Int, label: String): ResolvedDateRange {
        val c = Calendar.getInstance(timeZone).apply {
            clear()
            set(year, Calendar.JANUARY, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = c.timeInMillis
        c.set(year, Calendar.DECEMBER, 31, 23, 59, 59)
        c.set(Calendar.MILLISECOND, 999)
        return ResolvedDateRange(startMs = startMs, endMs = c.timeInMillis, label = label)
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

    private fun normalizeNumberWords(text: String): String {
        val map = mapOf(
            "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5",
            "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "ten" to "10",
            "eleven" to "11", "twelve" to "12", "fifteen" to "15", "twenty" to "20", "thirty" to "30"
        )
        var out = text
        map.forEach { (w, d) ->
            out = out.replace(Regex("""\b$w\b"""), d)
        }
        return out
    }

    companion object {
        private val MONTH_LOOKUP = mapOf(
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
        private val MONTH_REGEX_ALT = MONTH_LOOKUP.keys.sortedByDescending { it.length }.joinToString("|")
    }
}
