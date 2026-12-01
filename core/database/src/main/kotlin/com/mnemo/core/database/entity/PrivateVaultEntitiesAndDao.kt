package com.mnemo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.vault.PrivateVaultRecord
import kotlinx.coroutines.flow.Flow

/**
 * Room entity stored exclusively inside [com.mnemo.core.database.PrivateVaultDatabase].
 * Architecturally contains zero cloud sync/archive columns.
 */
@Entity(
    tableName = "private_vault_items",
    indices = [
        Index(value = ["source_type"]),
        Index(value = ["created_at"]),
        Index(value = ["person_name"]),
        Index(value = ["content_hash"])
    ]
)
data class PrivateVaultEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "source_type")
    val sourceType: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "content")
    val content: String,

    @ColumnInfo(name = "person_name")
    val personName: String? = null,

    @ColumnInfo(name = "source_uri")
    val sourceUri: String = "",

    @ColumnInfo(name = "source_package")
    val sourcePackage: String? = null,

    @ColumnInfo(name = "sensitivity_level")
    val sensitivityLevel: String = SensitivityLevel.CONFIDENTIAL.name,

    @ColumnInfo(name = "content_hash")
    val contentHash: String,

    @ColumnInfo(name = "created_at")
    val createdAt: Long,

    @ColumnInfo(name = "last_accessed_at")
    val lastAccessedAt: Long,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,

    @ColumnInfo(name = "metadata_json")
    val metadataJson: String = "{}"
) {
    fun toDomainModel(): PrivateVaultRecord {
        return PrivateVaultRecord(
            id = id,
            sourceType = try {
                DataSourceType.valueOf(sourceType)
            } catch (_: IllegalArgumentException) {
                DataSourceType.FILE
            },
            title = title,
            content = content,
            personName = personName,
            sourceUri = sourceUri,
            sourcePackage = sourcePackage,
            sensitivityLevel = SensitivityLevel.fromStorageName(sensitivityLevel).let {
                if (it == SensitivityLevel.CRITICAL) SensitivityLevel.CONFIDENTIAL else it
            },
            contentHash = contentHash,
            createdAt = createdAt,
            lastAccessedAt = lastAccessedAt,
            updatedAt = updatedAt,
            metadata = MetadataJsonSerializer.decode(metadataJson)
        )
    }

    companion object {
        fun fromDomainModel(record: PrivateVaultRecord): PrivateVaultEntity {
            val hash = record.contentHash.ifBlank {
                MemoryEntity.computeHash(record.sourceType.name, record.title, record.content)
            }
            return PrivateVaultEntity(
                id = record.id,
                sourceType = record.sourceType.name,
                title = record.title,
                content = record.content,
                personName = record.personName,
                sourceUri = record.sourceUri,
                sourcePackage = record.sourcePackage,
                sensitivityLevel = record.sensitivityLevel.name,
                contentHash = hash,
                createdAt = record.createdAt,
                lastAccessedAt = record.lastAccessedAt,
                updatedAt = record.updatedAt,
                metadataJson = MetadataJsonSerializer.encode(record.metadata)
            )
        }
    }
}

@Entity(tableName = "private_vault_fts")
@Fts4(contentEntity = PrivateVaultEntity::class)
data class PrivateVaultFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowId: Int,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "content")
    val content: String,

    @ColumnInfo(name = "person_name")
    val personName: String?
)

@Dao
interface PrivateVaultDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: PrivateVaultEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<PrivateVaultEntity>)

    @Query("SELECT * FROM private_vault_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PrivateVaultEntity?

    @Query("SELECT * FROM private_vault_items WHERE content_hash = :hash LIMIT 1")
    suspend fun getByContentHash(hash: String): PrivateVaultEntity?

    @Query("SELECT * FROM private_vault_items ORDER BY created_at DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<PrivateVaultEntity>

    @Query("""
        SELECT private_vault_items.* FROM private_vault_items
        JOIN private_vault_fts ON private_vault_items.rowid = private_vault_fts.rowid
        WHERE private_vault_fts MATCH :query
        ORDER BY private_vault_items.created_at DESC
        LIMIT :limit
    """)
    suspend fun searchFts(query: String, limit: Int = 30): List<PrivateVaultEntity>

    @Query("""
        SELECT * FROM private_vault_items
        WHERE title LIKE '%' || :query || '%'
           OR content LIKE '%' || :query || '%'
           OR person_name LIKE '%' || :query || '%'
        ORDER BY created_at DESC LIMIT :limit
    """)
    suspend fun searchSimple(query: String, limit: Int = 30): List<PrivateVaultEntity>

    @Query("UPDATE private_vault_items SET last_accessed_at = :accessedAtMs WHERE id = :id")
    suspend fun touchLastAccessed(id: String, accessedAtMs: Long)

    @Query("DELETE FROM private_vault_items WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM private_vault_items WHERE source_type = :sourceType")
    suspend fun deleteBySource(sourceType: String): Int

    @Query("DELETE FROM private_vault_items")
    suspend fun deleteAll(): Int

    @Query("SELECT COUNT(*) FROM private_vault_items")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM private_vault_items")
    fun observeCount(): Flow<Int>
}
