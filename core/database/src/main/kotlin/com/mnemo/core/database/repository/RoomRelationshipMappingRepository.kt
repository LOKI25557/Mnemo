package com.mnemo.core.database.repository

import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.entity.PersonAlbumMappingEntity
import com.mnemo.core.database.entity.RelationshipMappingDao
import com.mnemo.core.database.entity.RelationshipMappingEntity
import com.mnemo.core.model.vault.PersonAlbumMapping
import com.mnemo.core.model.vault.RelationshipMapping
import com.mnemo.core.model.vault.RelationshipMappingRepository

class RoomRelationshipMappingRepository(
    private val dao: RelationshipMappingDao
) : RelationshipMappingRepository {

    override suspend fun upsertRelationship(mapping: RelationshipMapping) {
        MnemoDatabase.withOperation {
            dao.upsertRelationship(RelationshipMappingEntity.fromDomainModel(mapping))
        }
    }

    override suspend fun findByAlias(alias: String): RelationshipMapping? =
        MnemoDatabase.withOperation {
            dao.getRelationshipByKey(RelationshipMappingEntity.normalizeKey(alias))?.toDomainModel()
        }

    override suspend fun getAllRelationships(): List<RelationshipMapping> =
        MnemoDatabase.withOperation {
            dao.getAllRelationships().map { it.toDomainModel() }
        }

    override suspend fun deleteRelationship(alias: String): Boolean =
        MnemoDatabase.withOperation {
            dao.deleteRelationship(RelationshipMappingEntity.normalizeKey(alias)) > 0
        }

    override suspend fun upsertPersonAlbum(mapping: PersonAlbumMapping) {
        MnemoDatabase.withOperation {
            dao.upsertPersonAlbum(PersonAlbumMappingEntity.fromDomainModel(mapping))
        }
    }

    override suspend fun findAlbumsForAlias(alias: String): List<PersonAlbumMapping> =
        MnemoDatabase.withOperation {
            dao.getAlbumsForAlias(alias.trim().lowercase()).map { it.toDomainModel() }
        }

    override suspend fun getAllPersonAlbums(): List<PersonAlbumMapping> =
        MnemoDatabase.withOperation {
            dao.getAllPersonAlbums().map { it.toDomainModel() }
        }

    override suspend fun deletePersonAlbum(alias: String, albumName: String): Boolean =
        MnemoDatabase.withOperation {
            dao.deletePersonAlbum(PersonAlbumMappingEntity.buildId(alias, albumName)) > 0
        }
}
