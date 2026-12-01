package com.mnemo.connectors.calls

import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import androidx.core.content.ContextCompat
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.CallLogConnector
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Concrete Android Call Log connector for on-device call history query resolution.
 * Requires READ_CALL_LOG permission.
 * Implemented for Nikitha (System Connectors).
 */
class AndroidCallLogConnector(
    private val context: Context
) : CallLogConnector {

    private val dateTimeFormat = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault())

    override suspend fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
    }

    override suspend fun getRecentCalls(limit: Int): List<MemoryItem> {
        return queryCallLog(selection = null, selectionArgs = null, limit = limit)
    }

    override suspend fun getCallsForContact(contactNameOrNumber: String, limit: Int): List<MemoryItem> {
        if (contactNameOrNumber.isBlank()) return emptyList()
        val trimmed = contactNameOrNumber.trim()
        val query = "%$trimmed%"
        val selection = "${CallLog.Calls.CACHED_NAME} LIKE ? OR ${CallLog.Calls.NUMBER} LIKE ?"
        val selectionArgs = arrayOf(query, query)
        val direct = queryCallLog(selection = selection, selectionArgs = selectionArgs, limit = limit)
        if (direct.isNotEmpty()) return direct

        // Fallback fuzzy scan across recent call records
        val recent = getRecentCalls(limit = 100)
        return recent.filter {
            it.title.contains(trimmed, ignoreCase = true) ||
                it.content.contains(trimmed, ignoreCase = true)
        }.take(limit)
    }

    override suspend fun getMissedCalls(limit: Int): List<MemoryItem> {
        val selection = "${CallLog.Calls.TYPE} = ?"
        val selectionArgs = arrayOf(CallLog.Calls.MISSED_TYPE.toString())
        return queryCallLog(selection = selection, selectionArgs = selectionArgs, limit = limit)
    }

    suspend fun getCallsInRange(startTime: Long, endTime: Long, limit: Int = 50): List<MemoryItem> {
        val selection = "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.DATE} <= ?"
        val selectionArgs = arrayOf(startTime.toString(), endTime.toString())
        return queryCallLog(selection = selection, selectionArgs = selectionArgs, limit = limit)
    }

    private suspend fun queryCallLog(
        selection: String?,
        selectionArgs: Array<String>?,
        limit: Int
    ): List<MemoryItem> {
        if (!hasPermission()) return emptyList()

        val calls = mutableListOf<MemoryItem>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )

        val sortOrder = "${CallLog.Calls.DATE} DESC"

        try {
            val cursor = context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )

            cursor?.use {
                val idIdx = it.getColumnIndex(CallLog.Calls._ID)
                val nameIdx = it.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val numberIdx = it.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIdx = it.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = it.getColumnIndex(CallLog.Calls.DATE)
                val durIdx = it.getColumnIndex(CallLog.Calls.DURATION)

                while (it.moveToNext() && calls.size < limit) {
                    val id = if (idIdx >= 0) it.getString(idIdx) ?: "" else ""
                    val name = if (nameIdx >= 0) it.getString(nameIdx) ?: "" else ""
                    val number = if (numberIdx >= 0) it.getString(numberIdx) ?: "" else ""
                    val type = if (typeIdx >= 0) it.getInt(typeIdx) else CallLog.Calls.INCOMING_TYPE
                    val dateMillis = if (dateIdx >= 0) it.getLong(dateIdx) else 0L
                    val durationSeconds = if (durIdx >= 0) it.getLong(durIdx) else 0L

                    val typeStr = when (type) {
                        CallLog.Calls.INCOMING_TYPE -> "Incoming call"
                        CallLog.Calls.OUTGOING_TYPE -> "Outgoing call"
                        CallLog.Calls.MISSED_TYPE -> "Missed call"
                        CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
                        CallLog.Calls.REJECTED_TYPE -> "Rejected call"
                        CallLog.Calls.BLOCKED_TYPE -> "Blocked call"
                        else -> "Call"
                    }

                    val displayName = name.ifBlank { number.ifBlank { "Unknown" } }
                    val formattedDate = if (dateMillis > 0) dateTimeFormat.format(Date(dateMillis)) else "Unknown date"

                    val durationStr = if (durationSeconds > 0) {
                        val mins = durationSeconds / 60
                        val secs = durationSeconds % 60
                        if (mins > 0) " (${mins}m ${secs}s)" else " (${secs}s)"
                    } else ""

                    val content = "$typeStr with $displayName on $formattedDate$durationStr"

                    calls.add(
                        MemoryItem(
                            id = "call_$id",
                            sourceType = DataSourceType.CALL_LOG,
                            title = "$typeStr: $displayName",
                            content = content,
                            timestamp = dateMillis,
                            personName = name.ifBlank { null },
                            sourceUri = "content://call_log/calls/$id"
                        )
                    )
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }

        return calls
    }
}
