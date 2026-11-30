package com.mnemo.connectors.calendar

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

/**
 * Concrete Android Calendar Provider connector.
 * Provides on-device calendar query resolution with human-readable timestamps,
 * event locations, and relative date range support.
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

    override suspend fun getEvents(startTime: Long, endTime: Long): List<MemoryItem> {
        if (!hasPermission()) return emptyList()

        val events = mutableListOf<MemoryItem>()
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.ALL_DAY
        )
        val selection = "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
        val selectionArgs = arrayOf(startTime.toString(), endTime.toString())

        try {
            val cursor = context.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${CalendarContract.Events.DTSTART} ASC LIMIT 50"
            )

            cursor?.use {
                val idIdx = it.getColumnIndex(CalendarContract.Events._ID)
                val titleIdx = it.getColumnIndex(CalendarContract.Events.TITLE)
                val descIdx = it.getColumnIndex(CalendarContract.Events.DESCRIPTION)
                val startIdx = it.getColumnIndex(CalendarContract.Events.DTSTART)
                val endIdx = it.getColumnIndex(CalendarContract.Events.DTEND)
                val locIdx = it.getColumnIndex(CalendarContract.Events.EVENT_LOCATION)
                val allDayIdx = it.getColumnIndex(CalendarContract.Events.ALL_DAY)

                while (it.moveToNext()) {
                    val id = if (idIdx >= 0) it.getString(idIdx) ?: "" else ""
                    val title = if (titleIdx >= 0) it.getString(titleIdx) ?: "Event" else "Event"
                    val desc = if (descIdx >= 0) it.getString(descIdx) ?: "" else ""
                    val start = if (startIdx >= 0) it.getLong(startIdx) else startTime
                    val end = if (endIdx >= 0) it.getLong(endIdx) else start
                    val location = if (locIdx >= 0) it.getString(locIdx) ?: "" else ""
                    val isAllDay = if (allDayIdx >= 0) it.getInt(allDayIdx) == 1 else false

                    val formattedTime = if (isAllDay) {
                        "All day (${dateFormat.format(Date(start))})"
                    } else if (end > start && (end - start) < 24 * 60 * 60 * 1000) {
                        "${dateTimeFormat.format(Date(start))} – ${timeFormat.format(Date(end))}"
                    } else {
                        dateTimeFormat.format(Date(start))
                    }

                    val contentDetails = buildString {
                        append("Scheduled: ").append(formattedTime)
                        if (location.isNotBlank()) {
                            append(" | Location: ").append(location)
                        }
                        if (desc.isNotBlank()) {
                            append(" | Details: ").append(desc.take(200))
                        }
                    }

                    events.add(
                        MemoryItem(
                            id = "event_$id",
                            sourceType = DataSourceType.CALENDAR,
                            title = title,
                            content = contentDetails,
                            timestamp = start,
                            sourceUri = "content://com.android.calendar/events/$id"
                        )
                    )
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }

        return events
    }

    override suspend fun searchEvents(query: String): List<MemoryItem> {
        if (!hasPermission() || query.isBlank()) return emptyList()

        val now = System.currentTimeMillis()
        val window = 60L * 24 * 60 * 60 * 1000 // 60 days before and after
        val events = getEvents(now - window, now + window)

        return events.filter {
            it.title.contains(query, ignoreCase = true) ||
            it.content.contains(query, ignoreCase = true)
        }
    }
}
