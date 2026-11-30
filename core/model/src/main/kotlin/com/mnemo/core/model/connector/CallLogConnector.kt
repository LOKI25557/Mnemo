package com.mnemo.core.model.connector

import com.mnemo.core.model.MemoryItem

/**
 * Contract for on-device Call Log provider integration.
 * Enables query resolution for call history, missed calls, and last interaction timestamps.
 * Assigned to Nikitha (System Connectors).
 */
interface CallLogConnector {
    /**
     * Checks if the required READ_CALL_LOG runtime permission is granted.
     */
    suspend fun hasPermission(): Boolean

    /**
     * Retrieves recent call history records up to [limit].
     */
    suspend fun getRecentCalls(limit: Int = 20): List<MemoryItem>

    /**
     * Retrieves call history records associated with [contactNameOrNumber].
     */
    suspend fun getCallsForContact(contactNameOrNumber: String, limit: Int = 10): List<MemoryItem>

    /**
     * Retrieves recent missed call records up to [limit].
     */
    suspend fun getMissedCalls(limit: Int = 10): List<MemoryItem>
}
