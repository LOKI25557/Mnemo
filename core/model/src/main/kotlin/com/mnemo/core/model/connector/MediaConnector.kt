package com.mnemo.core.model.connector

import com.mnemo.core.model.MemoryItem

data class MediaAlbumSummary(
    val bucketId: String,
    val displayName: String,
    val itemCount: Int,
    val coverUri: String,
    val latestTimestampMs: Long
)

enum class MediaAccessLevel {
    NONE,
    PARTIAL_USER_SELECTED,
    FULL
}

/**
 * On-device MediaStore Photos/Videos & Album retrieval connector.
 * Uses lazy content:// URIs without duplicating full media binaries into encrypted SQLite.
 */
interface MediaConnector {
    suspend fun hasPermission(): Boolean
    fun getAccessLevel(): MediaAccessLevel = MediaAccessLevel.NONE
    suspend fun getAlbums(limit: Int = 60): List<MediaAlbumSummary>
    suspend fun searchMedia(
        query: String,
        startTimeMs: Long? = null,
        endTimeMs: Long? = null,
        limit: Int = 30
    ): List<MemoryItem>
}
