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
        if (!mapping.confirmedByUser) return
        MnemoDatabase.withOperation {
            dao.upsertRelationship(RelationshipMappingEntity.fromDomainModel(mapping))
        }
    }

    override suspend fun findByAlias(alias: String, accountId: String): RelationshipMapping? =
        MnemoDatabase.withOperation {
            val key = RelationshipMappingEntity.normalizeKey(alias, accountId)
            dao.getRelationshipByKey(key)?.toDomainModel()
        }

    override suspend fun getAllRelationships(accountId: String): List<RelationshipMapping> =
        MnemoDatabase.withOperation {
            val cleanAccount = RelationshipMappingEntity.normalizeAccountId(accountId)
            dao.getAllRelationshipsForAccount(cleanAccount).map { it.toDomainModel() }
        }

    override suspend fun getAliasesForContact(contactId: String, accountId: String): List<RelationshipMapping> =
        MnemoDatabase.withOperation {
            val cleanAccount = RelationshipMappingEntity.normalizeAccountId(accountId)
            dao.getAliasesForContact(contactId, cleanAccount).map { it.toDomainModel() }
        }

    override suspend fun renameAlias(oldAlias: String, newAlias: String, accountId: String): Boolean =
        MnemoDatabase.withOperation {
            val cleanNew = newAlias.trim()
            if (cleanNew.isBlank()) return@withOperation false
            val oldKey = RelationshipMappingEntity.normalizeKey(oldAlias, accountId)
            val existing = dao.getRelationshipByKey(oldKey) ?: return@withOperation false
            val updated = existing.copy(
                aliasKey = RelationshipMappingEntity.normalizeKey(cleanNew, accountId),
                aliasDisplay = cleanNew,
                updatedAt = System.currentTimeMillis()
            )
            dao.deleteRelationship(oldKey)
            dao.upsertRelationship(updated)
            true
        }

    override suspend fun deleteRelationship(alias: String, accountId: String): Boolean =
        MnemoDatabase.withOperation {
            dao.deleteRelationship(RelationshipMappingEntity.normalizeKey(alias, accountId)) > 0
        }

    override suspend fun resetRelationships(accountId: String): Int =
        MnemoDatabase.withOperation {
            dao.deleteRelationshipsForAccount(RelationshipMappingEntity.normalizeAccountId(accountId))
        }

    override suspend fun incrementUsage(alias: String, accountId: String) {
        MnemoDatabase.withOperation {
            dao.incrementUsage(RelationshipMappingEntity.normalizeKey(alias, accountId))
        }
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
