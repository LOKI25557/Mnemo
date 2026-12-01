package com.mnemo.connectors.calendar

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.CalendarConnector
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Concrete Android Calendar Provider connector.
 * Uses [CalendarContract.Instances] so recurring events expand accurately across
 * the requested window, and supports user-confirmed event creation.
 */
class AndroidCalendarConnector(
    private val context: Context
) : CalendarConnector {

    private val dateTimeFormat = SimpleDateFormat("EEE, MMM d, yyyy 'at' h:mm a", Locale.getDefault())
    private val timeFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())

    override suspend fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasWritePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.WRITE_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
    }

    override suspend fun getEvents(startTime: Long, endTime: Long): List<MemoryItem> {
        if (!hasPermission()) return emptyList()

        val events = mutableListOf<MemoryItem>()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.EVENT_TIMEZONE
        )

        val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uriBuilder, startTime)
        ContentUris.appendId(uriBuilder, endTime)

        try {
            val cursor = context.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC LIMIT 60"
            )

            cursor?.use {
                val idIdx = it.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                val titleIdx = it.getColumnIndex(CalendarContract.Instances.TITLE)
                val descIdx = it.getColumnIndex(CalendarContract.Instances.DESCRIPTION)
                val startIdx = it.getColumnIndex(CalendarContract.Instances.BEGIN)
                val endIdx = it.getColumnIndex(CalendarContract.Instances.END)
                val locIdx = it.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val allDayIdx = it.getColumnIndex(CalendarContract.Instances.ALL_DAY)
                val calNameIdx = it.getColumnIndex(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
                val tzIdx = it.getColumnIndex(CalendarContract.Instances.EVENT_TIMEZONE)

                while (it.moveToNext()) {
                    val id = if (idIdx >= 0) it.getString(idIdx) ?: "" else ""
                    val title = if (titleIdx >= 0) it.getString(titleIdx) ?: "Event" else "Event"
                    val desc = if (descIdx >= 0) it.getString(descIdx) ?: "" else ""
                    val start = if (startIdx >= 0) it.getLong(startIdx) else startTime
                    val end = if (endIdx >= 0) it.getLong(endIdx) else start
                    val location = if (locIdx >= 0) it.getString(locIdx) ?: "" else ""
                    val isAllDay = if (allDayIdx >= 0) it.getInt(allDayIdx) == 1 else false
                    val calName = if (calNameIdx >= 0) it.getString(calNameIdx) ?: "" else ""
                    val timezone = if (tzIdx >= 0) it.getString(tzIdx) ?: "" else ""

                    val formattedTime = if (isAllDay) {
                        "All day (${dateFormat.format(Date(start))})"
                    } else if (end > start && (end - start) < 24 * 60 * 60 * 1000) {
                        "${dateTimeFormat.format(Date(start))} – ${timeFormat.format(Date(end))}"
                    } else {
                        dateTimeFormat.format(Date(start))
                    }

                    val contentDetails = buildString {
                        append("Scheduled: ").append(formattedTime)
                        if (calName.isNotBlank()) {
                            append(" | Calendar: ").append(calName)
                        }
                        if (location.isNotBlank()) {
                            append(" | Location: ").append(location)
                        }
                        if (desc.isNotBlank()) {
                            append(" | Details: ").append(desc.take(240))
                        }
                    }

                    events.add(
                        MemoryItem(
                            id = "event_${id}_$start",
                            sourceType = DataSourceType.CALENDAR,
                            title = title,
                            content = contentDetails,
                            timestamp = start,
                            sourceUri = "content://com.android.calendar/events/$id",
                            metadata = buildMap {
                                put("eventId", id)
                                if (calName.isNotBlank()) put("calendar", calName)
                                if (timezone.isNotBlank()) put("timezone", timezone)
                                if (location.isNotBlank()) put("location", location)
                            }
                        )
                    )
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }

        return events
    }

    override suspend fun searchEvents(query: String): List<MemoryItem> {
        if (!hasPermission() || query.isBlank()) return emptyList()

        val now = System.currentTimeMillis()
        val window = 60L * 24 * 60 * 60 * 1000
        val events = getEvents(now - window, now + window)

        return events.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.content.contains(query, ignoreCase = true)
        }
    }

    /**
     * Inserts a calendar event when the user grants WRITE_CALENDAR and explicitly confirms creation.
     */
    suspend fun createEvent(
        title: String,
        startTimeMs: Long,
        endTimeMs: Long,
        description: String = "",
        location: String = "",
        calendarId: Long? = null
    ): MemoryItem? {
        if (!hasWritePermission() || title.isBlank() || endTimeMs <= startTimeMs) return null

        val targetCalendarId = calendarId ?: findPrimaryWritableCalendarId() ?: return null
        val values = ContentValues().apply {
            put(CalendarContract.Events.DTSTART, startTimeMs)
            put(CalendarContract.Events.DTEND, endTimeMs)
            put(CalendarContract.Events.TITLE, title.trim())
            if (description.isNotBlank()) put(CalendarContract.Events.DESCRIPTION, description.trim())
            if (location.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, location.trim())
            put(CalendarContract.Events.CALENDAR_ID, targetCalendarId)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }

        return try {
            val insertedUri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: return null
            val eventId = insertedUri.lastPathSegment ?: System.currentTimeMillis().toString()
            MemoryItem(
                id = "event_${eventId}_$startTimeMs",
                sourceType = DataSourceType.CALENDAR,
                title = title.trim(),
                content = "Scheduled: ${dateTimeFormat.format(Date(startTimeMs))} – ${timeFormat.format(Date(endTimeMs))}",
                timestamp = startTimeMs,
                sourceUri = insertedUri.toString(),
                metadata = mapOf("eventId" to eventId, "createdByMnemo" to "true")
            )
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun findPrimaryWritableCalendarId(): Long? {
        if (!hasPermission()) return null
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
                arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
                "${CalendarContract.Calendars.IS_PRIMARY} DESC LIMIT 1"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIdx = cursor.getColumnIndex(CalendarContract.Calendars._ID)
                    if (idIdx >= 0) return cursor.getLong(idIdx)
                }
            }
        } catch (_: Exception) {}
        return null
    }
}
