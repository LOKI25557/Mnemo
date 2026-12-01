package com.mnemo.core.model.connector

import com.mnemo.core.model.MemoryItem

/**
 * Android system connector interface for local calendar events.
 * Implemented in `:connectors` (Dadu's ownership).
 */
interface CalendarConnector {
    /**
     * Checks if READ_CALENDAR permission is granted.
     */
    suspend fun hasPermission(): Boolean

    /**
     * Retrieves calendar events occurring within a specified time window.
     *
     * @param startTime Unix epoch timestamp (ms) start boundary.
     * @param endTime Unix epoch timestamp (ms) end boundary.
     */
    suspend fun getEvents(startTime: Long, endTime: Long): List<MemoryItem>

    /**
     * Searches calendar events matching a title, description, or attendee query.
     */
    suspend fun searchEvents(query: String): List<MemoryItem>

    /**
     * Checks if WRITE_CALENDAR permission is currently granted.
     */
    fun canWriteCalendar(): Boolean = false

    /**
     * Creates a calendar event (including all-day / yearly recurring birthdays) with duplicate prevention.
     * Implementations should fall back cleanly to launching Calendar insert UI when direct write is unavailable.
     */
    suspend fun createCalendarEvent(
        title: String,
        startTimeMs: Long,
        endTimeMs: Long,
        description: String = "",
        location: String = "",
        isAllDay: Boolean = false,
        rrule: String? = null
    ): MemoryItem? = null
}
