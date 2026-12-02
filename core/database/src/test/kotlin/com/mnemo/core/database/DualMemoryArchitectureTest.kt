package com.mnemo.core.database

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.cloud.CloudProviderStatus
import com.mnemo.core.model.cloud.DisabledCloudArchiveRepository
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.privacy.SyncState
import com.mnemo.core.model.vault.PrivateVaultRecord
import com.mnemo.core.model.vault.TemporaryMemoryRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DualMemoryArchitectureTest {

    @Test
    fun disabledCloudArchiveRepositoryReportsNotConfiguredAndNeverMarksSynced() = runBlocking {
        val repo = DisabledCloudArchiveRepository()
        val status = repo.getProviderStatus()
        assertFalse(status.isConfigured)
        assertEquals(CloudProviderStatus.DEFAULT_STATUS_MESSAGE, status.displayStatus)

        val record = TemporaryMemoryRecord(
            id = "temp_1",
            sourceId = "note_1",
            sourceType = DataSourceType.FILE,
            title = "Grocery Reminder",
            content = "Buy coffee beans tomorrow",
            sensitivityLevel = SensitivityLevel.CLOUD_ELIGIBLE,
            contentHash = "hash123",
            cloudEligible = true,
            userApprovedForCloud = true,
            syncState = SyncState.LOCAL_ONLY
        )
        val batchResult = repo.uploadBatch(listOf(record))
        assertEquals(0, batchResult.uploadedCount)
        assertEquals(CloudProviderStatus.DEFAULT_STATUS_MESSAGE, batchResult.message)
        assertFalse(repo.verifyUploadIntegrity("temp_1", "hash123"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun temporaryAndPrivateModelsRejectCriticalSecretsAtConstruction() {
        PrivateVaultRecord(
            id = "vault_bad",
            sourceType = DataSourceType.MESSAGE,
            title = "OTP",
            content = "Never persist OTP",
            sensitivityLevel = SensitivityLevel.CRITICAL,
            contentHash = "abc"
        )
    }

    @Test
    fun distinctKeyAliasesExistForGeneralVaultAndCloudArchive() {
        val aliases = setOf(
            com.mnemo.core.model.security.KeyStoreProvider.DEFAULT_KEY_ALIAS,
            com.mnemo.core.model.security.KeyStoreProvider.PRIVATE_VAULT_KEY_ALIAS,
            com.mnemo.core.model.security.KeyStoreProvider.CLOUD_ARCHIVE_KEY_ALIAS,
            com.mnemo.core.model.security.KeyStoreProvider.CLOUD_SESSION_KEY_ALIAS
        )
        assertEquals(4, aliases.size)
    }

    @Test
    fun archiveMetadataEntityPreservesSyncLifecycleAndLocalSearchFields() {
        val model = com.mnemo.core.model.cloud.ArchiveMetadataRecord(
            memoryId = "mem_public_1",
            accountId = "acct_one",
            ownerHash = "acct_one",
            objectKey = "accounts/acct_one/memories/mem_public_1.enc",
            sourceType = DataSourceType.FILE,
            titlePreview = "Public Study Note: Distributed Consensus",
            keywordsSummary = "raft paxos distributed",
            contentHash = "sha_abc",
            createdAt = 1000L,
            archivedAt = 2000L,
            ciphertextSizeBytes = 512L,
            ciphertextChecksum = "0".repeat(64),
            encryptionVersion = 1,
            syncState = SyncState.SYNCED,
            localPayloadPruned = true,
            localPayloadPrunedAt = 3000L,
            originalLocalBytes = 1024L
        )
        val roundTripped = com.mnemo.core.database.entity.ArchiveMetadataEntity
            .fromDomainModel(model)
            .toDomainModel()
        assertEquals(model.memoryId, roundTripped.memoryId)
        assertEquals(model.accountId, roundTripped.accountId)
        assertEquals(SyncState.SYNCED, roundTripped.syncState)
        assertEquals(1024L, roundTripped.originalLocalBytes)
        assertEquals(true, roundTripped.localPayloadPruned)
    }
}
