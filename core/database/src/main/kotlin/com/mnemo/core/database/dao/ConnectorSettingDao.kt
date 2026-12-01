package com.mnemo.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mnemo.core.database.entity.ConnectorSettingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ConnectorSettingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ConnectorSettingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<ConnectorSettingEntity>)

    @Query("SELECT * FROM connector_settings WHERE connector_id = :connectorId LIMIT 1")
    suspend fun getById(connectorId: String): ConnectorSettingEntity?

    @Query("SELECT * FROM connector_settings ORDER BY connector_id ASC")
    suspend fun getAll(): List<ConnectorSettingEntity>

    @Query("SELECT * FROM connector_settings ORDER BY connector_id ASC")
    fun observeAll(): Flow<List<ConnectorSettingEntity>>

    @Query("SELECT COUNT(*) FROM connector_settings")
    suspend fun count(): Int

    @Query("DELETE FROM connector_settings WHERE connector_id = :connectorId")
    suspend fun deleteById(connectorId: String): Int

    @Query("DELETE FROM connector_settings")
    suspend fun deleteAll(): Int
}
