package com.mnemo.core.security

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.cloud.ArchiveMetadataRecord
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.privacy.SyncState
import com.mnemo.core.model.vault.TemporaryMemoryRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudArchiveEncryptionAndPolicyTest {

    private val policy = CloudArchivePolicy(MnemoPrivacyShield())

    private fun approvedStudyRecord(
        id: String = "note_study_1",
        content: String = "Distributed systems consensus notes: Raft leader election and log replication."
    ) = TemporaryMemoryRecord(
        id = id,
        sourceId = id,
        sourceType = DataSourceType.FILE,
        title = "Study Note: Consensus",
        content = content,
        contentHash = MnemoPrivacyShield.computeContentHash(DataSourceType.FILE, "Study Note: Consensus", content),
        createdAt = 1_700_000_000_000L,
        lastAccessedAt = 1_700_000_000_000L,
        sensitivityLevel = SensitivityLevel.CLOUD_ELIGIBLE,
        retentionEligible = true,
        cloudEligible = true,
        userApprovedForCloud = true,
        syncState = SyncState.LOCAL_ONLY
    )

    @Test
    fun encryptsAndDecryptsRoundTripWithUniqueIvAndAadBinding() {
        val key = MemoryEncryptionManager.generateEphemeralTestAesKey()
        val manager = MemoryEncryptionManager(fallbackSessionKey = key)
        val record = approvedStudyRecord()

        val enc1 = manager.encryptRecord(record, ownerAccountKey = "acct_user_a")
        val enc2 = manager.encryptRecord(record, ownerAccountKey = "acct_user_a")

        // Random IV guarantees semantic security across repeated encryptions of identical plaintext
        assertFalse(enc1.ciphertextBytes.contentEquals(enc2.ciphertextBytes))
        assertNotEquals(enc1.nonceBase64, enc2.nonceBase64)
        assertEquals(12, java.util.Base64.getDecoder().decode(enc1.nonceBase64).size)
        assertNotEquals(enc1.ciphertextChecksumSha256, enc2.ciphertextChecksumSha256)

        val plaintextBlob = String(enc1.ciphertextBytes, Charsets.ISO_8859_1)
        assertFalse("Ciphertext must not leak plaintext content", plaintextBlob.contains("Raft leader election"))

        val decrypted = manager.decryptRecord(
            memoryId = record.id,
            ownerAccountKey = "acct_user_a",
            ciphertextBytes = enc1.ciphertextBytes,
            expectedChecksumSha256 = enc1.ciphertextChecksumSha256
        )
        assertEquals(record.id, decrypted.id)
        assertEquals(record.title, decrypted.title)
        assertEquals(record.content, decrypted.content)

        // Swapping owner account fails GCM AAD verification
        assertThrows(Exception::class.java) {
            manager.decryptRecord(
                memoryId = record.id,
                ownerAccountKey = "acct_user_b",
                ciphertextBytes = enc1.ciphertextBytes,
                expectedChecksumSha256 = enc1.ciphertextChecksumSha256
            )
        }

        // Tampering checksum fails SHA-256 verification before decryption
        assertThrows(SecurityException::class.java) {
            manager.decryptRecord(
                memoryId = record.id,
                ownerAccountKey = "acct_user_a",
                ciphertextBytes = enc1.ciphertextBytes,
                expectedChecksumSha256 = "0".repeat(64)
            )
        }
    }

    @Test
    fun policyRejectsConfidentialOtpsContactsAndUnapprovedRecords() {
        assertTrue(policy.checkUploadEligibility(approvedStudyRecord()).isEligible)

        val otpSpoof = approvedStudyRecord(
            id = "bad_otp",
            content = "Your login OTP is 491022. Do not share."
        )
        assertFalse(policy.checkUploadEligibility(otpSpoof).isEligible)

        val contactRecord = approvedStudyRecord(id = "bad_contact").copy(sourceType = DataSourceType.CONTACT)
        assertFalse(policy.checkUploadEligibility(contactRecord).isEligible)

        val unknownRecord = approvedStudyRecord(id = "bad_unknown").copy(sensitivityLevel = SensitivityLevel.UNKNOWN)
        assertFalse(policy.checkUploadEligibility(unknownRecord).isEligible)

        val unapprovedRecord = approvedStudyRecord(id = "bad_unapproved").copy(userApprovedForCloud = false)
        assertFalse(policy.checkUploadEligibility(unapprovedRecord).isEligible)

        val oversizedRecord = approvedStudyRecord(
            id = "bad_huge",
            content = "A".repeat(250 * 1024)
        )
        assertFalse(policy.checkUploadEligibility(oversizedRecord).isEligible)

        val videoFileRecord = approvedStudyRecord(id = "bad_video").copy(
            title = "lecture_recording.mp4",
            metadata = mapOf("mimeType" to "video/mp4")
        )
        assertFalse(policy.checkUploadEligibility(videoFileRecord).isEligible)

        val photoRecord = approvedStudyRecord(id = "bad_photo").copy(
            title = "vacation.jpg",
            metadata = mapOf("mimeType" to "image/jpeg")
        )
        assertFalse(policy.checkUploadEligibility(photoRecord).isEligible)

        val blankUnknown = approvedStudyRecord(id = "bad_blank", content = "   ").copy(title = "")
        assertFalse(policy.checkUploadEligibility(blankUnknown).isEligible)

        val mixedSensitive = approvedStudyRecord(
            id = "bad_mixed",
            content = "General summary of meeting. Also confidential exam paper answer key attached."
        )
        assertFalse(policy.checkUploadEligibility(mixedSensitive).isEligible)
    }

    @Test
    fun enforcesDelayed7DayRetentionClockSafetyAndOptInCleanup() {
        val base = 1_760_000_000_000L
        val hourMs = 3_600_000L
        val dayMs = CloudArchivePolicy.DAY_MS
        val fresh = approvedStudyRecord(id = "mem_delay_1").copy(
            createdAt = base,
            lastAccessedAt = base,
            lastContentModifiedAt = base,
            metadata = mapOf("owner_account_id" to "acct_owner_a")
        )

        // 1. Newly created record rejected
        val newlyCreated = policy.checkUploadEligibility(
            fresh,
            CloudUploadContext(expectedAccountId = "acct_owner_a", retentionDays = 7, nowMs = base + 60_000L)
        )
        assertFalse(newlyCreated.isEligible)
        assertTrue(newlyCreated.remainingRetentionMs > 6 * dayMs)

        // 2. Aged 6 days and 23 hours rejected with exact 1 hour remaining
        val sixDays23Hrs = policy.checkUploadEligibility(
            fresh,
            CloudUploadContext(expectedAccountId = "acct_owner_a", retentionDays = 7, nowMs = base + 6 * dayMs + 23 * hourMs)
        )
        assertFalse(sixDays23Hrs.isEligible)
        assertEquals(hourMs, sixDays23Hrs.remainingRetentionMs)

        // 3. Aged 7 full days eligible
        val sevenFullDays = policy.checkUploadEligibility(
            fresh,
            CloudUploadContext(expectedAccountId = "acct_owner_a", retentionDays = 7, nowMs = base + 7 * dayMs)
        )
        assertTrue(sevenFullDays.isEligible)

        // 4. Edited memory resets retention period
        val edited = fresh.copy(lastContentModifiedAt = base + 5 * dayMs)
        assertFalse(
            policy.checkUploadEligibility(
                edited,
                CloudUploadContext(expectedAccountId = "acct_owner_a", retentionDays = 7, nowMs = base + 8 * dayMs)
            ).isEligible
        )

        // 5. Backward clock manipulation rejected safely
        assertFalse(
            policy.checkUploadEligibility(
                fresh,
                CloudUploadContext(
                    expectedAccountId = "acct_owner_a",
                    retentionDays = 7,
                    nowMs = base + 7 * dayMs,
                    lastTrustedClockMs = base + 10 * dayMs
                )
            ).isEligible
        )

        // 6. Disabled archival, Never-archive, Wi-Fi-only on cellular, and cross-account mismatch rejected
        assertFalse(policy.checkUploadEligibility(fresh, CloudUploadContext(cloudArchivingEnabled = false, nowMs = base + 10 * dayMs)).isEligible)
        assertFalse(policy.checkUploadEligibility(fresh, CloudUploadContext(retentionDays = -1, nowMs = base + 10 * dayMs)).isEligible)
        assertFalse(policy.checkUploadEligibility(fresh, CloudUploadContext(wifiOnly = true, isUnmeteredNetwork = false, nowMs = base + 10 * dayMs)).isEligible)
        assertFalse(policy.checkUploadEligibility(fresh, CloudUploadContext(expectedAccountId = "acct_other_b", nowMs = base + 10 * dayMs)).isEligible)

        // 7. Zero-day override cannot bypass 7-day floor
        assertFalse(policy.checkUploadEligibility(fresh, CloudUploadContext(retentionDays = 0, nowMs = base + 3 * dayMs)).isEligible)
    }

    @Test
    fun localPayloadPruningEnforcesCommitIntegrityAndRetentionWindow() {
        val record = approvedStudyRecord()
        val archiveMeta = ArchiveMetadataRecord(
            memoryId = record.id,
            accountId = "acct_a",
            ownerHash = "acct_a",
            objectKey = "d1://mnemo-metadata/acct_a/${record.id}",
            sourceType = DataSourceType.FILE,
            titlePreview = record.title,
            keywordsSummary = "consensus raft",
            contentHash = record.contentHash,
            createdAt = record.createdAt,
            archivedAt = record.createdAt + 1000L,
            ciphertextSizeBytes = 256L,
            ciphertextChecksum = "a".repeat(64),
            syncState = SyncState.SYNCED,
            lastError = CloudArchivePolicy.READBACK_VERIFIED_MARKER
        )

        val dayMs = 24L * 60L * 60L * 1000L
        // Not old enough yet (2 days < 7 days)
        assertFalse(
            policy.canPruneLocalPayload(
                record = record,
                archiveMetadata = archiveMeta,
                cloudArchivingEnabled = true,
                storageOptimizationEnabled = true,
                retentionDays = 7,
                nowMs = record.createdAt + 2 * dayMs
            )
        )
        // Local copy retained by default when storageOptimizationEnabled == false
        assertFalse(
            policy.canPruneLocalPayload(
                record = record,
                archiveMetadata = archiveMeta,
                cloudArchivingEnabled = true,
                storageOptimizationEnabled = false,
                retentionDays = 7,
                nowMs = record.createdAt + 8 * dayMs
            )
        )
        // Old enough + verified read-back + explicit opt-in -> safe to prune
        assertTrue(
            policy.canPruneLocalPayload(
                record = record,
                archiveMetadata = archiveMeta,
                cloudArchivingEnabled = true,
                storageOptimizationEnabled = true,
                retentionDays = 7,
                nowMs = record.createdAt + 8 * dayMs
            )
        )
        // Pinned record never pruned even past retention
        val pinned = record.copy(metadata = mapOf("pinned" to "true"))
        assertFalse(
            policy.canPruneLocalPayload(
                record = pinned,
                archiveMetadata = archiveMeta,
                cloudArchivingEnabled = true,
                storageOptimizationEnabled = true,
                retentionDays = 7,
                nowMs = record.createdAt + 8 * dayMs
            )
        )
    }
}
