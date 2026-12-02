package com.mnemo.core.model.connector

import com.mnemo.core.model.MemoryItem

/**
 * Android system connector interface for local contacts access.
 * Implemented in `:connectors` (Dadu's ownership).
 */
interface ContactsConnector {
    /**
     * Checks if the required READ_CONTACTS permission is granted.
     */
    suspend fun hasPermission(): Boolean

    /**
     * Searches local contacts matching a query string (name, phone, email).
     */
    suspend fun searchContacts(query: String): List<MemoryItem>

    /**
     * Retrieves full contact details for a specific contact identifier.
     */
    suspend fun getContactById(id: String): MemoryItem?

    /**
     * Checks if direct CALL_PHONE permission is granted.
     */
    fun hasCallPermission(): Boolean = false

    /**
     * Places a call (with ACTION_CALL when CALL_PHONE is granted, or opens ACTION_DIAL pre-filled).
     */
    suspend fun placeCall(phoneNumber: String): Boolean = false

    /**
     * Enumerates authorized contacts up to [limit] for local contextual vocabulary indexing.
     */
    suspend fun listAllContacts(limit: Int = 250): List<MemoryItem> = emptyList()
}
