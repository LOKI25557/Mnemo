package com.mnemo.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mnemo.core.database.entity.ReminderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: ReminderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<ReminderEntity>)

    @Query("UPDATE reminders SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAt: Long): Int

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("SELECT * FROM reminders ORDER BY COALESCE(due_at, created_at) ASC")
    suspend fun getAll(): List<ReminderEntity>

    @Query("SELECT COUNT(*) FROM reminders")
    suspend fun count(): Int

    @Query("SELECT * FROM reminders WHERE status = :status ORDER BY COALESCE(due_at, created_at) ASC")
    suspend fun getByStatus(status: String): List<ReminderEntity>

    @Query("SELECT * FROM reminders ORDER BY COALESCE(due_at, created_at) ASC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("DELETE FROM reminders")
    suspend fun deleteAll(): Int
}
