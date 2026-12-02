package com.mnemo.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mnemo.core.database.entity.TelemetryEventEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TelemetryEventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: TelemetryEventEntity)

    @Query("SELECT * FROM telemetry_events WHERE uploaded = 0 ORDER BY completed_at ASC LIMIT :limit")
    suspend fun getPendingUpload(limit: Int = 50): List<TelemetryEventEntity>

    @Query("SELECT COUNT(*) FROM telemetry_events WHERE uploaded = 0")
    suspend fun countPendingUpload(): Int

    @Query("UPDATE telemetry_events SET uploaded = 1 WHERE event_id IN (:eventIds)")
    suspend fun markUploaded(eventIds: List<String>)

    @Query("SELECT * FROM telemetry_events WHERE completed_at >= :sinceMs ORDER BY completed_at DESC LIMIT :limit")
    suspend fun getSince(sinceMs: Long, limit: Int = 500): List<TelemetryEventEntity>

    @Query("SELECT * FROM telemetry_events ORDER BY completed_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 250): Flow<List<TelemetryEventEntity>>

    @Query("""
        DELETE FROM telemetry_events
        WHERE uploaded = 1
          AND event_id NOT IN (
            SELECT event_id FROM telemetry_events ORDER BY completed_at DESC LIMIT 500
          )
    """)
    suspend fun trimOldUploaded(): Int

    @Query("DELETE FROM telemetry_events")
    suspend fun deleteAll(): Int
}
