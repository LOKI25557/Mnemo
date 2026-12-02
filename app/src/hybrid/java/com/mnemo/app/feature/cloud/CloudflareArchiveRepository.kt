package com.mnemo.app.feature.cloud

import android.app.Activity
import android.content.Intent
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.cloud.ArchiveMetadataRecord
import com.mnemo.core.model.cloud.CloudArchivePage
import com.mnemo.core.model.cloud.CloudProviderStatus
import com.mnemo.core.model.cloud.CloudStorageUsage
import com.mnemo.core.model.cloud.CloudSyncBatchResult
import com.mnemo.core.model.cloud.FutureCloudArchiveRepository
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.privacy.SyncState
import com.mnemo.core.model.repository.EmbeddingRepository
import com.mnemo.core.model.security.AuditLogger
import com.mnemo.core.model.security.KeyStoreProvider
import com.mnemo.core.model.vault.TemporaryMemoryRecord
import com.mnemo.core.security.CloudArchivePolicy
import com.mnemo.core.security.CloudUploadContext
import com.mnemo.core.security.MemoryEncryptionManager
import com.mnemo.core.security.MnemoPrivacyShield
import com.mnemo.app.feature.settings.AppPreferencesManager
import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.repository.RoomArchiveMetadataRepository
import com.mnemo.core.database.repository.RoomMemoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Production Hybrid Cloudflare Workers + D1 archive engine acting as Mnemo's SINGLE
 * policy-enforcing archive gateway ([FutureCloudArchiveRepository] + [CloudArchiveBridge]).
 *
 * Guarantees:
 * - Zero connection to PrivateVaultDatabase or PrivateVaultRepository.
 * - Every upload (periodic, Sync Now, retry, or direct call) passes through [CloudArchivePolicy].
 * - Enforces minimum 7-day retention (`max(createdAt, lastContentModifiedAt) + retentionDays`),
 *   clock regression protection, fresh on-device privacy reclassification, and explicit consent.
 * - Retains verified local copies by default unless explicit storage optimization opt-in is enabled.
 * - Maintains a durable offline remote-deletion queue when previously eligible records become private or deleted.
 */
class CloudflareArchiveRepository(
    private val database: MnemoDatabase,
    private val memoryRepository: RoomMemoryRepository,
    private val archiveMetadataRepository: RoomArchiveMetadataRepository,
    private val embeddingRepository: EmbeddingRepository,
    private val keyStoreProvider: KeyStoreProvider,
    private val privacyShield: MnemoPrivacyShield,
    private val preferencesManager: AppPreferencesManager,
    private val authManager: CloudGoogleAuthManager,
    private val apiClient: CloudflareApiClient,
    private val auditLogger: AuditLogger,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val isUnmeteredNetworkProvider: () -> Boolean = { true }
) : FutureCloudArchiveRepository, CloudArchiveBridge {

    private val policy = CloudArchivePolicy(privacyShield)
    private val encryptionManager = MemoryEncryptionManager(keyStoreProvider = keyStoreProvider)
    private val gatewayMutex = Mutex()
    private var lastCheckpoint: String? = null

    @Volatile
    var lastBlockedAttemptsCount: Int = 0
        private set

    override val archiveRepository: FutureCloudArchiveRepository
        get() = this

    override val accountStatus: StateFlow<CloudAccountStatus>
        get() = authManager.accountStatus

    override fun isAvailableInBuild(): Boolean = true
    override fun blockedUploadAttemptsCount(): Int = lastBlockedAttemptsCount
    override fun activeAccountId(): String = authManager.activeOwnerId()
    override fun getWorkerBaseUrl(): String = authManager.getWorkerBaseUrl()
    override fun setWorkerBaseUrl(url: String) = authManager.setWorkerBaseUrl(url)
    override fun setWebClientId(clientId: String) = authManager.setWebClientId(clientId)

    override fun buildGoogleSignInIntent(activity: Activity): Intent? =
        authManager.buildGoogleSignInIntent(activity)

    override suspend fun handleGoogleSignInResult(data: Intent?): Boolean =
        authManager.handleGoogleSignInResult(data)

    override suspend fun disconnectAccount(): Boolean =
        authManager.disconnectAccount()

    override fun getProviderStatus(): CloudProviderStatus {
        val acct = authManager.accountStatus.value
        val prefs = preferencesManager.state.value
        val workerConfigured = acct.workerUrl.isNotBlank()
        val configured = workerConfigured && acct.isSignedIn && prefs.isCloudArchivingEnabled &&
            prefs.dataRetentionDays != CloudStorageUsage.RETENTION_NEVER_DAYS
        val statusText = when {
            !workerConfigured -> "Cloudflare Worker URL not configured."
            !acct.isSignedIn -> "Sign in with Google identity to connect Cloudflare D1 archive."
            prefs.dataRetentionDays == CloudStorageUsage.RETENTION_NEVER_DAYS -> "Retention set to Never archive — all memories local."
            !prefs.isCloudArchivingEnabled -> "Connected (${acct.email ?: acct.ownerId}) — Delayed archiving paused."
            else -> "Cloudflare Workers + D1 (${prefs.dataRetentionDays}d local retention)"
        }
        return CloudProviderStatus(
            isConfigured = configured,
            providerName = "Cloudflare Workers + D1 (Delayed E2EE)",
            displayStatus = statusText
        )
    }

    /**
     * Single centralized gateway entry point enforcing ALL privacy, consent, network,
     * quota, clock-integrity, and minimum-retention gates before encryption or network I/O.
     */
    override suspend fun uploadBatch(records: List<TemporaryMemoryRecord>): CloudSyncBatchResult = withContext(Dispatchers.IO) {
        gatewayMutex.withLock {
            val prefs = preferencesManager.state.value
            val now = nowMs()
            preferencesManager.advanceTrustedClock(now)

            if (!prefs.isCloudArchivingEnabled) {
                return@withContext CloudSyncBatchResult(
                    attemptedCount = 0,
                    uploadedCount = 0,
                    skippedCount = records.size,
                    failedCount = 0,
                    nextCheckpointToken = lastCheckpoint,
                    message = "Cloud archiving is disabled in Privacy & Storage settings."
                )
            }
            if (prefs.dataRetentionDays == CloudStorageUsage.RETENTION_NEVER_DAYS) {
                return@withContext CloudSyncBatchResult(
                    attemptedCount = 0,
                    uploadedCount = 0,
                    skippedCount = records.size,
                    failedCount = 0,
                    nextCheckpointToken = lastCheckpoint,
                    message = "Retention policy is set to Never archive; memories remain local."
                )
            }

            val workerUrl = getWorkerBaseUrl()
            val session = authManager.getValidSessionToken()
            if (workerUrl.isBlank() || session == null) {
                return@withContext CloudSyncBatchResult(
                    attemptedCount = 0,
                    uploadedCount = 0,
                    skippedCount = records.size,
                    failedCount = 0,
                    nextCheckpointToken = lastCheckpoint,
                    message = "Sign in with Google and configure Cloudflare Worker URL first."
                )
            }

            val localUsed = archiveMetadataRepository.sumSyncedBytesForAccount(session.ownerId)
            val effectiveQuota = prefs.cloudQuotaBytes.coerceAtMost(CloudStorageUsage.DEFAULT_QUOTA_BYTES)
            val unmetered = isUnmeteredNetworkProvider()

            val eligibleRecords = mutableListOf<TemporaryMemoryRecord>()
            var skippedPrivacyOrPolicy = 0
            val retentionRemainingList = mutableListOf<Long>()

            for (rec in records.take(20)) {
                val gateCtx = CloudUploadContext(
                    isHybridBuild = true,
                    cloudArchivingEnabled = prefs.isCloudArchivingEnabled,
                    isAuthenticated = true,
                    expectedAccountId = session.ownerId,
                    retentionDays = prefs.dataRetentionDays,
                    wifiOnly = prefs.cloudWifiOnly,
                    isUnmeteredNetwork = unmetered,
                    projectedOwnerUsedBytes = localUsed,
                    ownerQuotaBytes = effectiveQuota,
                    nowMs = now,
                    lastTrustedClockMs = prefs.lastTrustedClockMs
                )
                val check = policy.checkUploadEligibility(rec, gateCtx)
                if (check.isEligible) {
                    eligibleRecords += rec
                } else {
                    skippedPrivacyOrPolicy++
                    if (check.remainingRetentionMs > 0L && check.remainingRetentionMs < Long.MAX_VALUE) {
                        retentionRemainingList += check.remainingRetentionMs
                    }
                }
            }
            lastBlockedAttemptsCount += skippedPrivacyOrPolicy

            if (eligibleRecords.isEmpty()) {
                val msg = if (retentionRemainingList.isNotEmpty()) {
                    val minWait = CloudArchivePolicy.formatRemainingDuration(retentionRemainingList.min())
                    "No memories are currently eligible for cloud archival. ${retentionRemainingList.size} approved item(s) remain in local retention (earliest eligible in $minWait)."
                } else {
                    "No memories are currently eligible for cloud archival."
                }
                return@withContext CloudSyncBatchResult(
                    attemptedCount = 0,
                    uploadedCount = 0,
                    skippedCount = skippedPrivacyOrPolicy,
                    failedCount = 0,
                    nextCheckpointToken = lastCheckpoint,
                    message = msg
                )
            }

            val payloads = mutableListOf<com.mnemo.core.security.EncryptedArchivePayload>()
            val payloadById = linkedMapOf<String, com.mnemo.core.security.EncryptedArchivePayload>()
            val recordById = linkedMapOf<String, TemporaryMemoryRecord>()
            var projectedUsed = localUsed

            for (rec in eligibleRecords) {
                val encWall = System.currentTimeMillis()
                val encNanos = System.nanoTime()
                val encResult = runCatching {
                    encryptionManager.encryptRecord(rec, session.ownerId)
                }
                val encrypted = encResult.getOrNull()
                com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                    operationName = "ENCRYPTION",
                    eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
                    startedAtWallMs = encWall,
                    startedNanos = encNanos,
                    success = encrypted != null,
                    errorCategory = if (encrypted != null) "NONE" else "ENCRYPTION_ERROR"
                )
                if (encrypted == null ||
                    encrypted.ciphertextBytes.size > CloudStorageUsage.MAX_RECORD_PAYLOAD_BYTES ||
                    projectedUsed + encrypted.ciphertextBytes.size > effectiveQuota
                ) {
                    skippedPrivacyOrPolicy++
                    continue
                }
                projectedUsed += encrypted.ciphertextBytes.size
                payloads += encrypted
                payloadById[rec.id] = encrypted
                recordById[rec.id] = rec

                archiveMetadataRepository.upsert(
                    ArchiveMetadataRecord(
                        memoryId = rec.id,
                        accountId = session.ownerId,
                        ownerHash = session.ownerId,
                        objectKey = "d1://mnemo-metadata/${session.ownerId}/${rec.id}",
                        sourceType = rec.sourceType,
                        titlePreview = rec.title.take(120),
                        keywordsSummary = buildCompactKeywords(rec),
                        contentHash = rec.contentHash,
                        createdAt = rec.createdAt,
                        archivedAt = now,
                        ciphertextSizeBytes = encrypted.ciphertextBytes.size.toLong(),
                        ciphertextChecksum = encrypted.ciphertextChecksumSha256,
                        encryptionVersion = encrypted.encryptionVersion,
                        syncState = SyncState.PENDING_SYNC,
                        originalLocalBytes = (rec.title.length + rec.content.length).toLong(),
                        updatedAt = now,
                        classificationConfidence = rec.classificationConfidence,
                        privacyPolicyVersion = rec.privacyPolicyVersion,
                        lastSyncAttemptAt = now,
                        retryCount = rec.retryCount + 1
                    )
                )
            }

            if (payloads.isEmpty()) {
                return@withContext CloudSyncBatchResult(
                    attemptedCount = eligibleRecords.size,
                    uploadedCount = 0,
                    skippedCount = skippedPrivacyOrPolicy,
                    failedCount = 0,
                    nextCheckpointToken = lastCheckpoint,
                    message = "No memories are currently eligible for cloud archival."
                )
            }

            val outcomes = apiClient.uploadBatch(
                workerBaseUrl = workerUrl,
                sessionToken = session.sessionToken,
                payloads = payloads,
                idempotencyPrefix = "sync_${now}"
            )

            if (outcomes == null) {
                for (rec in recordById.values) {
                    memoryRepository.updateCloudSyncOutcome(rec.id, SyncState.SYNC_FAILED, null, now, rec.retryCount + 1)
                    archiveMetadataRepository.getById(rec.id)?.let { existing ->
                        archiveMetadataRepository.upsert(
                            existing.copy(
                                syncState = SyncState.SYNC_FAILED,
                                lastError = "NETWORK_OR_AUTH_DEFERRED",
                                updatedAt = nowMs(),
                                lastSyncAttemptAt = now,
                                retryCount = existing.retryCount + 1
                            )
                        )
                    }
                }
                val msg = "Cloudflare upload deferred: Worker unreachable or authentication expired."
                preferencesManager.recordCloudSyncResult(now, msg)
                return@withContext CloudSyncBatchResult(
                    attemptedCount = payloads.size,
                    uploadedCount = 0,
                    skippedCount = skippedPrivacyOrPolicy,
                    failedCount = payloads.size,
                    nextCheckpointToken = lastCheckpoint,
                    message = msg
                )
            }

            var uploadedCount = 0
            var failedCount = 0
            for (out in outcomes) {
                val rec = recordById[out.memoryId] ?: continue
                val payload = payloadById[out.memoryId]
                val dto = out.item
                if (out.succeeded && dto != null && payload != null) {
                    // Read-back verification: download, verify SHA-256 checksum & decrypt locally before confirming
                    val readBack = apiClient.downloadEncryptedArchive(workerUrl, session.sessionToken, rec.id)
                    val readBackVerified = readBack != null &&
                        readBack.ciphertextChecksum.equals(payload.ciphertextChecksumSha256, ignoreCase = true) &&
                        runCatching {
                            val dec = encryptionManager.decryptRecord(
                                memoryId = rec.id,
                                ownerAccountKey = session.ownerId,
                                ciphertextBytes = readBack.ciphertextBytes,
                                expectedChecksumSha256 = payload.ciphertextChecksumSha256
                            )
                            dec.id == rec.id
                        }.getOrDefault(false)

                    if (readBackVerified) {
                        uploadedCount++
                        memoryRepository.updateCloudSyncOutcome(rec.id, SyncState.SYNCED, dto.archivedAt, now, 0)
                        archiveMetadataRepository.upsert(
                            ArchiveMetadataRecord(
                                memoryId = rec.id,
                                accountId = session.ownerId,
                                ownerHash = session.ownerId,
                                objectKey = dto.objectKey.ifBlank { "d1://mnemo-metadata/${session.ownerId}/${rec.id}" },
                                sourceType = rec.sourceType,
                                titlePreview = rec.title.take(120),
                                keywordsSummary = buildCompactKeywords(rec),
                                contentHash = rec.contentHash,
                                createdAt = rec.createdAt,
                                archivedAt = dto.archivedAt,
                                ciphertextSizeBytes = dto.ciphertextSize,
                                ciphertextChecksum = dto.ciphertextChecksum,
                                encryptionVersion = dto.encryptionVersion,
                                syncState = SyncState.SYNCED,
                                lastError = CloudArchivePolicy.READBACK_VERIFIED_MARKER,
                                originalLocalBytes = (rec.title.length + rec.content.length).toLong(),
                                updatedAt = nowMs(),
                                deletePendingRemote = false,
                                classificationConfidence = rec.classificationConfidence,
                                privacyPolicyVersion = rec.privacyPolicyVersion,
                                lastSyncAttemptAt = now,
                                retryCount = 0
                            )
                        )
                    } else {
                        failedCount++
                        memoryRepository.updateCloudSyncOutcome(rec.id, SyncState.SYNC_FAILED, null, now, rec.retryCount + 1)
                        archiveMetadataRepository.getById(rec.id)?.let { existing ->
                            archiveMetadataRepository.upsert(
                                existing.copy(
                                    syncState = SyncState.SYNC_FAILED,
                                    lastError = "READBACK_VERIFY_FAILED",
                                    updatedAt = nowMs(),
                                    lastSyncAttemptAt = now
                                )
                            )
                        }
                    }
                } else {
                    failedCount++
                    memoryRepository.updateCloudSyncOutcome(rec.id, SyncState.SYNC_FAILED, null, now, rec.retryCount + 1)
                    archiveMetadataRepository.getById(rec.id)?.let { existing ->
                        archiveMetadataRepository.upsert(
                            existing.copy(
                                syncState = SyncState.SYNC_FAILED,
                                lastError = out.errorCode ?: "REMOTE_REJECTED",
                                updatedAt = nowMs(),
                                lastSyncAttemptAt = now
                            )
                        )
                    }
                }
            }

            lastCheckpoint = now.toString()
            val msg = if (uploadedCount > 0) {
                "Archived and read-back verified $uploadedCount memory(s) to Cloudflare D1 ($failedCount failed, $skippedPrivacyOrPolicy held local)."
            } else {
                "No memories archived ($failedCount failed, $skippedPrivacyOrPolicy held local)."
            }
            preferencesManager.recordCloudSyncResult(now, msg)
            auditLogger.logAccess(
                sourceType = DataSourceType.FILE,
                action = "CLOUDFLARE_ARCHIVE_SYNC",
                details = msg
            )
            CloudSyncBatchResult(
                attemptedCount = payloads.size,
                uploadedCount = uploadedCount,
                skippedCount = skippedPrivacyOrPolicy,
                failedCount = failedCount,
                nextCheckpointToken = lastCheckpoint,
                message = msg
            )
        }
    }

    override suspend fun syncAndApplyRetention(): CloudSyncBatchResult {
        val tWall = System.currentTimeMillis()
        val tNanos = System.nanoTime()
        return try {
            // 1. Flush any queued remote deletions caused by reclassification to private or local deletion
            val remoteDeletedCount = flushPendingRemoteDeletions()

            // 2. Evaluate all approved non-synced items through the centralized retention & privacy gateway
            val candidates = memoryRepository.getAllCloudApprovedNotYetSynced(limit = 100)
            val uploadSummary = uploadBatch(candidates)

            // 3. Local cleanup is NEVER automatic unless user explicitly opted into storage optimization
            val reclaimed = applyRetentionCleanup()
            val extra = buildList {
                if (remoteDeletedCount > 0) add("Removed $remoteDeletedCount reclassified remote archive(s).")
                if (reclaimed > 0) add("Optimized $reclaimed local copy(s) after verified archive.")
            }
            val finalMsg = (listOf(uploadSummary.message) + extra).joinToString(" ").trim()
            val ok = uploadSummary.failedCount == 0
            com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                operationName = "CLOUD_SYNC",
                eventType = com.mnemo.core.model.telemetry.TelemetryEventType.HTTP_REQUEST,
                startedAtWallMs = tWall,
                startedNanos = tNanos,
                success = ok,
                httpStatus = if (ok) 200 else 503,
                errorCategory = if (ok) "NONE" else "SYNC_PARTIAL_FAILURE"
            )
            uploadSummary.copy(message = finalMsg)
        } catch (t: Throwable) {
            com.mnemo.core.model.telemetry.MnemoTelemetry.record(
                operationName = "CLOUD_SYNC",
                eventType = com.mnemo.core.model.telemetry.TelemetryEventType.HTTP_REQUEST,
                startedAtWallMs = tWall,
                startedNanos = tNanos,
                success = false,
                errorCategory = "SYNC_EXCEPTION"
            )
            throw t
        }
    }

    /**
     * Immediately revokes cloud eligibility when a memory is reclassified private or deleted,
     * queues durable remote deletion, and deletes from Cloudflare D1 if online.
     */
    override suspend fun onRecordPrivacyRestricted(memoryId: String): Boolean = withContext(Dispatchers.IO) {
        val now = nowMs()
        memoryRepository.setCloudApproval(memoryId, approved = false)
        val existing = archiveMetadataRepository.getById(memoryId) ?: return@withContext true
        archiveMetadataRepository.markPendingRemoteDelete(memoryId, now)

        val workerUrl = getWorkerBaseUrl()
        val session = authManager.getValidSessionToken()
        if (workerUrl.isNotBlank() && session != null && existing.accountId == session.ownerId) {
            val deleted = apiClient.deleteEncryptedArchive(workerUrl, session.sessionToken, memoryId)
            if (deleted) {
                archiveMetadataRepository.deleteForAccount(memoryId, session.ownerId)
                return@withContext true
            }
        }
        false
    }

    private suspend fun flushPendingRemoteDeletions(): Int {
        val workerUrl = getWorkerBaseUrl()
        val session = authManager.getValidSessionToken() ?: return 0
        if (workerUrl.isBlank()) return 0
        val pendingDeletes = archiveMetadataRepository.getPendingRemoteDeletions(session.ownerId, limit = 50)
        var cleared = 0
        for (item in pendingDeletes) {
            val ok = apiClient.deleteEncryptedArchive(workerUrl, session.sessionToken, item.memoryId)
            if (ok) {
                archiveMetadataRepository.deleteForAccount(item.memoryId, session.ownerId)
                cleared++
            }
        }
        return cleared
    }

    suspend fun applyRetentionCleanup(): Int = withContext(Dispatchers.IO) {
        val prefs = preferencesManager.state.value
        val ownerId = authManager.activeOwnerId()
        // Keep verified local copies by default unless user explicitly opts into storage optimization pruning
        if (!prefs.isStorageOptimizationPruneEnabled || !prefs.isCloudArchivingEnabled || ownerId == "default") {
            return@withContext 0
        }

        val now = nowMs()
        val syncedRecords = memoryRepository.getSyncedRetentionEligible(limit = 100)
        var prunedCount = 0

        for (rec in syncedRecords) {
            val meta = archiveMetadataRepository.getById(rec.id)
            if (meta?.accountId != ownerId) continue
            val canPrune = policy.canPruneLocalPayload(
                record = rec,
                archiveMetadata = meta,
                cloudArchivingEnabled = prefs.isCloudArchivingEnabled,
                storageOptimizationEnabled = prefs.isStorageOptimizationPruneEnabled,
                retentionDays = prefs.dataRetentionDays,
                nowMs = now,
                lastTrustedClockMs = prefs.lastTrustedClockMs
            )
            if (!canPrune) continue

            val origBytes = (rec.title.toByteArray().size + rec.content.toByteArray().size).toLong().coerceAtLeast(1L)
            val removedLocal = memoryRepository.deleteById(rec.id)
            if (removedLocal) {
                runCatching { embeddingRepository.deleteByMemoryId(rec.id) }
                archiveMetadataRepository.markLocalPayloadPruned(rec.id, ownerId, now, origBytes)
                prunedCount++
            }
        }

        if (prunedCount > 0) {
            database.runMaintenance()
        }
        prunedCount
    }

    override suspend fun retrieveArchived(checkpointToken: String?, limit: Int): CloudArchivePage = withContext(Dispatchers.IO) {
        val ownerId = authManager.activeOwnerId()
        val metas = archiveMetadataRepository.getAllForAccount(ownerId, limit)
            .filter { !it.deletePendingRemote }
        val records = metas.mapNotNull { meta ->
            if (!meta.localPayloadPruned) {
                memoryRepository.getById(meta.memoryId)?.let { item ->
                    TemporaryMemoryRecord(
                        id = item.id,
                        sourceId = item.sourceUri.ifBlank { item.id },
                        sourceType = item.sourceType,
                        title = item.title,
                        content = item.content,
                        personName = item.personName,
                        sourceUri = item.sourceUri,
                        metadata = item.metadata,
                        createdAt = item.timestamp,
                        sensitivityLevel = SensitivityLevel.CLOUD_ELIGIBLE,
                        contentHash = meta.contentHash,
                        cloudEligible = true,
                        userApprovedForCloud = true,
                        syncState = meta.syncState,
                        archivedAt = meta.archivedAt
                    )
                }
            } else {
                retrieveArchivedRecord(meta.memoryId)?.let { dec ->
                    TemporaryMemoryRecord(
                        id = dec.id,
                        sourceId = dec.sourceUri.ifBlank { dec.id },
                        sourceType = dec.sourceType,
                        title = dec.title,
                        content = dec.content,
                        personName = dec.personName,
                        sourceUri = dec.sourceUri,
                        metadata = dec.metadata,
                        createdAt = dec.timestamp,
                        sensitivityLevel = SensitivityLevel.CLOUD_ELIGIBLE,
                        contentHash = meta.contentHash,
                        cloudEligible = true,
                        userApprovedForCloud = true,
                        syncState = SyncState.SYNCED,
                        archivedAt = meta.archivedAt
                    )
                }
            }
        }
        CloudArchivePage(records = records, nextCheckpointToken = null)
    }

    override suspend fun retrieveArchivedRecord(memoryId: String): MemoryItem? = withContext(Dispatchers.IO) {
        val workerUrl = getWorkerBaseUrl()
        val session = authManager.getValidSessionToken() ?: return@withContext null
        val meta = archiveMetadataRepository.getById(memoryId)
        if (meta != null && (meta.accountId != session.ownerId || meta.deletePendingRemote)) return@withContext null

        val download = apiClient.downloadEncryptedArchive(workerUrl, session.sessionToken, memoryId)
            ?: return@withContext null

        val expectedHash = meta?.ciphertextChecksum ?: download.ciphertextChecksum
        val decWall = System.currentTimeMillis()
        val decNanos = System.nanoTime()
        val decAttempt = runCatching {
            encryptionManager.decryptRecord(
                memoryId = memoryId,
                ownerAccountKey = session.ownerId,
                ciphertextBytes = download.ciphertextBytes,
                expectedChecksumSha256 = expectedHash
            )
        }
        com.mnemo.core.model.telemetry.MnemoTelemetry.record(
            operationName = "LOCAL_DECRYPTION",
            eventType = com.mnemo.core.model.telemetry.TelemetryEventType.LOCAL_OPERATION,
            startedAtWallMs = decWall,
            startedNanos = decNanos,
            success = decAttempt.isSuccess,
            errorCategory = if (decAttempt.isSuccess) "NONE" else "DECRYPTION_ERROR"
        )
        val decrypted = decAttempt.getOrNull() ?: return@withContext null

        MemoryItem(
            id = decrypted.id,
            sourceType = decrypted.sourceType,
            title = decrypted.title,
            content = decrypted.content,
            personName = decrypted.personName,
            timestamp = decrypted.createdAt,
            sourceUri = decrypted.sourceUri,
            metadata = decrypted.metadata + mapOf(
                "archived_cloud" to "true",
                "cloud_provider" to "Cloudflare D1",
                "decrypted_locally" to "true"
            ),
            indexedAt = decrypted.archivedAt ?: System.currentTimeMillis()
        )
    }

    override suspend fun searchAndRetrieveArchived(
        query: String,
        keywords: List<String>,
        limit: Int
    ): CloudArchiveSearchOutcome = withContext(Dispatchers.IO) {
        val ownerId = authManager.activeOwnerId()
        if (ownerId == "default") return@withContext CloudArchiveSearchOutcome()

        val matches = archiveMetadataRepository.searchLocalIndex(ownerId, query, limit)
            .filter { it.syncState == SyncState.SYNCED && !it.deletePendingRemote && it.localPayloadPruned }
            .take(limit)
        if (matches.isEmpty()) return@withContext CloudArchiveSearchOutcome()

        fetchAndDecryptMatches(matches)
    }

    override suspend fun searchAndRetrieveArchivedByDateRange(
        startMs: Long,
        endMs: Long,
        limit: Int
    ): CloudArchiveSearchOutcome = withContext(Dispatchers.IO) {
        val ownerId = authManager.activeOwnerId()
        if (ownerId == "default") return@withContext CloudArchiveSearchOutcome()

        val matches = archiveMetadataRepository.searchLocalIndexByDateRange(ownerId, startMs, endMs, limit)
            .filter { it.syncState == SyncState.SYNCED && !it.deletePendingRemote }
            .take(limit)
        if (matches.isEmpty()) return@withContext CloudArchiveSearchOutcome()

        fetchAndDecryptMatches(matches)
    }

    private suspend fun fetchAndDecryptMatches(matches: List<ArchiveMetadataRecord>): CloudArchiveSearchOutcome {
        val decryptedItems = mutableListOf<MemoryItem>()
        val offlineNotices = mutableListOf<String>()

        for (meta in matches) {
            val localCopy = if (!meta.localPayloadPruned) memoryRepository.getById(meta.memoryId) else null
            if (localCopy != null) {
                decryptedItems += localCopy
                continue
            }
            val fetched = retrieveArchivedRecord(meta.memoryId)
            if (fetched != null) {
                decryptedItems += fetched
            } else {
                offlineNotices += "Archived record '${meta.titlePreview}' requires internet access to retrieve and decrypt from Cloudflare D1."
            }
        }
        return CloudArchiveSearchOutcome(decryptedItems = decryptedItems, offlineArchivedNotices = offlineNotices)
    }

    override suspend fun verifyUploadIntegrity(recordId: String, expectedContentHash: String): Boolean =
        withContext(Dispatchers.IO) {
            val meta = archiveMetadataRepository.getById(recordId) ?: return@withContext false
            meta.syncState == SyncState.SYNCED &&
                meta.lastError == CloudArchivePolicy.READBACK_VERIFIED_MARKER &&
                !meta.deletePendingRemote &&
                meta.contentHash == expectedContentHash &&
                meta.ciphertextChecksum.isNotBlank()
        }

    override suspend fun retryFailedUploads(): CloudSyncBatchResult {
        val rWall = System.currentTimeMillis()
        val rNanos = System.nanoTime()
        val ownerId = authManager.activeOwnerId()
        val failedIds = archiveMetadataRepository.getPendingOrFailedForAccount(ownerId, 25).map { it.memoryId }.toSet()
        val pendingRecords = memoryRepository.getAllCloudApprovedNotYetSynced(50)
            .filter { it.id in failedIds || it.syncState == SyncState.SYNC_FAILED }
        val result = uploadBatch(pendingRecords)
        com.mnemo.core.model.telemetry.MnemoTelemetry.record(
            operationName = "SYNC_RETRY",
            eventType = com.mnemo.core.model.telemetry.TelemetryEventType.HTTP_REQUEST,
            startedAtWallMs = rWall,
            startedNanos = rNanos,
            success = result.failedCount == 0,
            httpStatus = if (result.failedCount == 0) 200 else 503,
            errorCategory = if (result.failedCount == 0) "NONE" else "SYNC_RETRY_FAILED"
        )
        return result
    }

    override suspend fun syncIncremental(checkpointToken: String?): CloudSyncBatchResult =
        syncAndApplyRetention()

    override suspend fun deleteArchived(recordIds: List<String>): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        for (id in recordIds) {
            if (deleteArchivedRecord(id)) deleted++
        }
        deleted
    }

    override suspend fun deleteArchivedRecord(memoryId: String): Boolean = withContext(Dispatchers.IO) {
        val workerUrl = getWorkerBaseUrl()
        val session = authManager.getValidSessionToken() ?: return@withContext false
        val meta = archiveMetadataRepository.getById(memoryId)
        if (meta != null && meta.accountId != session.ownerId) return@withContext false

        val remoteDeleted = apiClient.deleteEncryptedArchive(workerUrl, session.sessionToken, memoryId)
        if (remoteDeleted) {
            archiveMetadataRepository.deleteForAccount(memoryId, session.ownerId)
            memoryRepository.updateCloudSyncOutcome(memoryId, SyncState.LOCAL_ONLY, null)
            true
        } else {
            archiveMetadataRepository.markPendingRemoteDelete(memoryId, nowMs())
            false
        }
    }

    override suspend fun getArchivedRecords(limit: Int): List<ArchiveMetadataRecord> = withContext(Dispatchers.IO) {
        archiveMetadataRepository.getAllForAccount(authManager.activeOwnerId(), limit)
            .filter { !it.deletePendingRemote }
    }

    override suspend fun getStorageUsage(): CloudStorageUsage = withContext(Dispatchers.IO) {
        val prefs = preferencesManager.state.value
        val acct = authManager.accountStatus.value
        val ownerId = acct.ownerId ?: "default"

        val localSum = archiveMetadataRepository.sumSyncedBytesForAccount(ownerId)
        val localCount = archiveMetadataRepository.countSyncedForAccount(ownerId)
        val pendingCount = archiveMetadataRepository.countPendingOrFailedForAccount(ownerId)
        val reclaimedBytes = archiveMetadataRepository.sumReclaimedLocalBytesForAccount(ownerId)

        val intervalMs = prefs.futureCloudSyncIntervalHours.toLong() * 3600_000L
        val nextEstimate = if (prefs.isCloudArchivingEnabled && prefs.lastCloudSyncAtMs > 0L) {
            prefs.lastCloudSyncAtMs + intervalMs
        } else null

        CloudStorageUsage(
            usedBytes = localSum,
            quotaBytes = prefs.cloudQuotaBytes,
            archivedCount = localCount,
            pendingCount = pendingCount,
            failedCount = 0,
            reclaimedLocalBytes = reclaimedBytes,
            lastSyncAtMs = prefs.lastCloudSyncAtMs.takeIf { it > 0L },
            nextSyncEstimateMs = nextEstimate,
            accountId = acct.ownerId,
            accountEmail = acct.email,
            isConnected = acct.isSignedIn,
            isEnabled = prefs.isCloudArchivingEnabled
        )
    }

    override suspend fun getCheckpoint(): String? = lastCheckpoint

    override suspend fun saveCheckpoint(token: String?) {
        lastCheckpoint = token
    }

    private fun buildCompactKeywords(record: TemporaryMemoryRecord): String {
        val stop = setOf("the", "and", "for", "with", "this", "that", "from", "into")
        return "${record.title} ${record.content.take(400)}"
            .lowercase()
            .split(Regex("[^\\p{L}\\p{N}_]+"))
            .filter { it.length >= 3 && it !in stop }
            .distinct()
            .take(18)
            .joinToString(" ")
    }
}
