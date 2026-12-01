package com.mnemo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.mnemo.core.model.vault.PersonAlbumMapping
import com.mnemo.core.model.vault.RelationshipMapping
import java.util.Locale

@Entity(tableName = "relationship_mappings")
data class RelationshipMappingEntity(
    @PrimaryKey
    @ColumnInfo(name = "alias_key")
    val aliasKey: String,

    @ColumnInfo(name = "alias_display")
    val aliasDisplay: String,

    @ColumnInfo(name = "contact_id")
    val contactId: String,

    @ColumnInfo(name = "contact_name")
    val contactName: String,

    @ColumnInfo(name = "phone_number")
    val phoneNumber: String? = null,

    @ColumnInfo(name = "confirmed_by_user")
    val confirmedByUser: Boolean = true,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDomainModel(): RelationshipMapping = RelationshipMapping(
        alias = aliasDisplay,
        contactId = contactId,
        contactName = contactName,
        phoneNumber = phoneNumber,
        confirmedByUser = confirmedByUser,
        updatedAt = updatedAt
    )

    companion object {
        fun normalizeKey(alias: String): String = alias.trim().lowercase(Locale.ROOT)
        fun fromDomainModel(mapping: RelationshipMapping): RelationshipMappingEntity = RelationshipMappingEntity(
            aliasKey = normalizeKey(mapping.alias),
            aliasDisplay = mapping.alias.trim(),
            contactId = mapping.contactId,
            contactName = mapping.contactName,
            phoneNumber = mapping.phoneNumber,
            confirmedByUser = mapping.confirmedByUser,
            updatedAt = mapping.updatedAt
        )
    }
}

@Entity(
    tableName = "person_album_mappings",
    indices = [Index(value = ["alias_key"])]
)
data class PersonAlbumMappingEntity(
    @PrimaryKey
    @ColumnInfo(name = "mapping_id")
    val mappingId: String,

    @ColumnInfo(name = "alias_key")
    val aliasKey: String,

    @ColumnInfo(name = "alias_display")
    val aliasDisplay: String,

    @ColumnInfo(name = "album_name")
    val albumName: String,

    @ColumnInfo(name = "bucket_id")
    val bucketId: String? = null,

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDomainModel(): PersonAlbumMapping = PersonAlbumMapping(
        alias = aliasDisplay,
        albumName = albumName,
        bucketId = bucketId,
        updatedAt = updatedAt
    )

    companion object {
        fun buildId(alias: String, albumName: String): String =
            "${alias.trim().lowercase(Locale.ROOT)}::${albumName.trim().lowercase(Locale.ROOT)}"

        fun fromDomainModel(mapping: PersonAlbumMapping): PersonAlbumMappingEntity = PersonAlbumMappingEntity(
            mappingId = buildId(mapping.alias, mapping.albumName),
            aliasKey = mapping.alias.trim().lowercase(Locale.ROOT),
            aliasDisplay = mapping.alias.trim(),
            albumName = mapping.albumName.trim(),
            bucketId = mapping.bucketId,
            updatedAt = mapping.updatedAt
        )
    }
}

@Dao
interface RelationshipMappingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRelationship(entity: RelationshipMappingEntity)

    @Query("SELECT * FROM relationship_mappings WHERE alias_key = :aliasKey LIMIT 1")
    suspend fun getRelationshipByKey(aliasKey: String): RelationshipMappingEntity?

    @Query("SELECT * FROM relationship_mappings ORDER BY updated_at DESC")
    suspend fun getAllRelationships(): List<RelationshipMappingEntity>

    @Query("DELETE FROM relationship_mappings WHERE alias_key = :aliasKey")
    suspend fun deleteRelationship(aliasKey: String): Int

    @Query("DELETE FROM relationship_mappings")
    suspend fun deleteAllRelationships(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersonAlbum(entity: PersonAlbumMappingEntity)

    @Query("SELECT * FROM person_album_mappings WHERE alias_key = :aliasKey ORDER BY updated_at DESC")
    suspend fun getAlbumsForAlias(aliasKey: String): List<PersonAlbumMappingEntity>

    @Query("SELECT * FROM person_album_mappings ORDER BY updated_at DESC")
    suspend fun getAllPersonAlbums(): List<PersonAlbumMappingEntity>

    @Query("DELETE FROM person_album_mappings WHERE mapping_id = :mappingId")
    suspend fun deletePersonAlbum(mappingId: String): Int

    @Query("DELETE FROM person_album_mappings")
    suspend fun deleteAllPersonAlbums(): Int
}
