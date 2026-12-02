package com.mnemo.core.security

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.cloud.ArchiveMetadataRecord
import com.mnemo.core.model.cloud.CloudStorageUsage
import com.mnemo.core.model.privacy.PrivacyEvaluationResult
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.model.privacy.SyncState
import com.mnemo.core.model.vault.TemporaryMemoryRecord

data class CloudEligibilityDecision(
    val isEligible: Boolean,
    val reason: String,
    val remainingRetentionMs: Long = 0L
)

data class CloudUploadContext(
    val isHybridBuild: Boolean = true,
    val cloudArchivingEnabled: Boolean = true,
    val isAuthenticated: Boolean = true,
    val expectedAccountId: String? = null,
    val retentionDays: Int = CloudStorageUsage.MIN_RETENTION_DAYS,
    val wifiOnly: Boolean = false,
    val isUnmeteredNetwork: Boolean = true,
    val projectedOwnerUsedBytes: Long = 0L,
    val ownerQuotaBytes: Long = CloudStorageUsage.DEFAULT_QUOTA_BYTES,
    val nowMs: Long = System.currentTimeMillis(),
    val lastTrustedClockMs: Long? = null
)

/**
 * Centralized Privacy Policy & Delayed Cloud Archival Gateway (`PrivacyPolicyEngine`).
 *
 * Enforces fail-closed, deny-by-default privacy across ALL upload paths:
 * - Blocks Offline builds, disabled cloud archival, unauthenticated sessions, and mismatched owners.
 * - Rejects CRITICAL, CONFIDENTIAL, GENERAL_PRIVATE, UNKNOWN, pinned, deleted, or unapproved items.
 * - Blocks non-allowlisted sources, media/photo/video/audio, >256 KB payloads, and low confidence (<0.80).
 * - Enforces mandatory minimum 7-day local retention (`archiveEligibleAt = max(createdAt, lastContentModifiedAt) + retention`).
 * - Protects against clock manipulation/regression (`lastTrustedClockMs` high-water guard and future-timestamp check).
 * - Never permits automatic local deletion unless explicit storage optimization + read-back verification pass.
 */
class CloudArchivePolicy(
    private val privacyShield: MnemoPrivacyShield = MnemoPrivacyShield(),
    private val allowedSourceTypes: Set<DataSourceType> = DEFAULT_ALLOWED_SOURCE_TYPES
) {

    fun checkUploadEligibility(
        record: TemporaryMemoryRecord,
        context: CloudUploadContext = CloudUploadContext()
    ): CloudEligibilityDecision {
        if (!context.isHybridBuild) {
            return CloudEligibilityDecision(false, "Offline build prohibits all cloud uploads.")
        }
        if (!context.cloudArchivingEnabled) {
            return CloudEligibilityDecision(false, "Cloud archival is disabled by user preference.")
        }
        if (!context.isAuthenticated) {
            return CloudEligibilityDecision(false, "Google identity session is not authenticated.")
        }
        val recordOwner = record.metadata["owner_account_id"]?.takeIf { it.isNotBlank() }
        if (recordOwner != null && !context.expectedAccountId.isNullOrBlank() && recordOwner != context.expectedAccountId) {
            return CloudEligibilityDecision(false, "Account ownership mismatch blocked upload.")
        }
        if (context.wifiOnly && !context.isUnmeteredNetwork) {
            return CloudEligibilityDecision(false, "Waiting for Wi-Fi / unmetered network per user setting.")
        }
        if (record.metadata["deleted"] == "true" ||
            record.metadata["pinned"] == "true" ||
            record.metadata["private"] == "true"
        ) {
            return CloudEligibilityDecision(false, "Record is deleted, pinned, or marked private locally.")
        }
        if (record.sourceType !in allowedSourceTypes) {
            return CloudEligibilityDecision(
                false,
                "Source type ${record.sourceType.name} is isolated locally by fail-closed allowlist."
            )
        }
        if (record.sensitivityLevel != SensitivityLevel.CLOUD_ELIGIBLE) {
            return CloudEligibilityDecision(
                false,
                "Classification ${record.sensitivityLevel.name} is blocked from cloud archiving."
            )
        }
        if (!record.cloudEligible || !record.userApprovedForCloud) {
            return CloudEligibilityDecision(
                false,
                "Record lacks explicit user approval for cloud archival."
            )
        }

        // Media & size guardrails (D1 free-tier + privacy)
        val mime = (record.metadata["mimeType"] ?: record.metadata["mime_type"]).orEmpty().lowercase()
        if (mime.startsWith("video/") || mime.startsWith("audio/") || mime.startsWith("image/")) {
            return CloudEligibilityDecision(false, "Media files ($mime) are excluded from cloud archiving.")
        }
        val pathCandidate = "${record.title} ${record.sourceUri}".lowercase()
        if (EXCLUDED_MEDIA_EXTENSIONS.any { ext -> pathCandidate.contains(".$ext") }) {
            return CloudEligibilityDecision(false, "Binary media extensions (photo/video/audio) are excluded from D1 archiving.")
        }
        val declaredSize = record.metadata["sizeBytes"]?.toLongOrNull() ?: 0L
        val utf8Bytes = record.title.toByteArray(Charsets.UTF_8).size +
            record.content.toByteArray(Charsets.UTF_8).size
        if (declaredSize > MAX_PLAIN_ARCHIVE_BYTES || utf8Bytes > MAX_PLAIN_ARCHIVE_BYTES) {
            return CloudEligibilityDecision(
                false,
                "Record exceeds 256 KB per-record free-tier D1 limit."
            )
        }
        if (context.projectedOwnerUsedBytes > context.ownerQuotaBytes) {
            return CloudEligibilityDecision(false, "Cloud account archive quota (${context.ownerQuotaBytes} bytes) exceeded.")
        }

        // Mandatory fresh on-device privacy reclassification before encryption
        val sourcePkg = record.metadata["package"] ?: record.metadata["source_package"]
        val freshEval = privacyShield.evaluate(
            text = record.content,
            title = record.title,
            sourceType = record.sourceType,
            sourcePackage = sourcePkg,
            isMarkedPrivateByUser = record.metadata["private"] == "true",
            isApprovedForCloud = record.userApprovedForCloud
        )
        if (freshEval.containsCriticalSecret ||
            freshEval.sensitivityLevel != SensitivityLevel.CLOUD_ELIGIBLE ||
            !freshEval.allowCloudArchive
        ) {
            val reason = freshEval.reasons.firstOrNull() ?: "Fresh privacy re-check marked record local-only"
            return CloudEligibilityDecision(false, reason)
        }
        if (freshEval.classificationConfidence < MIN_CLASSIFICATION_CONFIDENCE) {
            return CloudEligibilityDecision(false, "Classification confidence below conservative threshold ($MIN_CLASSIFICATION_CONFIDENCE).")
        }
        if (freshEval.privacyPolicyVersion < PrivacyEvaluationResult.CURRENT_POLICY_VERSION) {
            return CloudEligibilityDecision(false, "Outdated privacy policy version requires reclassification.")
        }

        // Delayed archival + clock-manipulation safety checks
        if (context.retentionDays == CloudStorageUsage.RETENTION_NEVER_DAYS) {
            return CloudEligibilityDecision(false, "Retention is set to Never archive; all memories stay local.")
        }
        val lastKnown = context.lastTrustedClockMs
        if (lastKnown != null && lastKnown > 0L && context.nowMs + CLOCK_BACKWARD_TOLERANCE_MS < lastKnown) {
            return CloudEligibilityDecision(
                false,
                "Device clock regression detected; delaying archival safely.",
                remainingRetentionMs = Long.MAX_VALUE
            )
        }
        val basisTime = maxOf(record.createdAt, record.lastContentModifiedAt)
        if (basisTime > context.nowMs) {
            return CloudEligibilityDecision(
                false,
                "Memory timestamp is in the future relative to current clock; keeping local.",
                remainingRetentionMs = Long.MAX_VALUE
            )
        }
        val effectiveRetentionDays = context.retentionDays.coerceAtLeast(CloudStorageUsage.MIN_RETENTION_DAYS)
        val requiredEligibleAt = computeArchiveEligibleAt(
            createdAt = record.createdAt,
            lastContentModifiedAt = record.lastContentModifiedAt,
            retentionDays = effectiveRetentionDays
        )
        val effectiveEligibleAt = maxOf(requiredEligibleAt, record.archiveEligibleAt.takeIf { it != Long.MAX_VALUE } ?: requiredEligibleAt)
        if (context.nowMs < effectiveEligibleAt) {
            val remainingMs = (effectiveEligibleAt - context.nowMs).coerceAtLeast(1L)
            return CloudEligibilityDecision(
                isEligible = false,
                reason = "Within mandatory ${effectiveRetentionDays}-day local retention (${formatRemainingDuration(remainingMs)} remaining).",
                remainingRetentionMs = remainingMs
            )
        }

        return CloudEligibilityDecision(true, "Approved non-sensitive record passed all privacy and retention gates.")
    }

    /**
     * Local copy is KEPT by default even after verified cloud archival.
     * Local plaintext deletion is permitted ONLY when explicit [storageOptimizationEnabled] consent is active,
     * remote archive is read-back verified, and minimum 7-day retention has elapsed.
     */
    fun canPruneLocalPayload(
        record: TemporaryMemoryRecord,
        archiveMetadata: ArchiveMetadataRecord?,
        cloudArchivingEnabled: Boolean,
        storageOptimizationEnabled: Boolean = false,
        retentionDays: Int,
        nowMs: Long = System.currentTimeMillis(),
        lastTrustedClockMs: Long? = null
    ): Boolean {
        if (!storageOptimizationEnabled || !cloudArchivingEnabled) return false
        if (record.metadata["pinned"] == "true" || !record.retentionEligible) return false
        val uploadCheck = checkUploadEligibility(
            record = record,
            context = CloudUploadContext(
                isHybridBuild = true,
                cloudArchivingEnabled = cloudArchivingEnabled,
                isAuthenticated = true,
                retentionDays = retentionDays,
                nowMs = nowMs,
                lastTrustedClockMs = lastTrustedClockMs
            )
        )
        if (!uploadCheck.isEligible) return false
        if (archiveMetadata == null) return false
        if (archiveMetadata.syncState != SyncState.SYNCED) return false
        if (archiveMetadata.lastError != READBACK_VERIFIED_MARKER) return false
        if (archiveMetadata.objectKey.isBlank() || archiveMetadata.ciphertextChecksum.isBlank()) return false
        if (archiveMetadata.ciphertextSizeBytes <= 0L) return false
        if (archiveMetadata.contentHash.isNotBlank() &&
            record.contentHash.isNotBlank() &&
            archiveMetadata.contentHash != record.contentHash
        ) {
            return false
        }
        return true
    }

    companion object {
        const val DAY_MS = 24L * 60L * 60L * 1000L
        const val CLOCK_BACKWARD_TOLERANCE_MS = 60L * 60L * 1000L
        const val MIN_CLASSIFICATION_CONFIDENCE = 0.80f
        const val MAX_PLAIN_ARCHIVE_BYTES = 220 * 1024 // Leaves safe headroom for GCM envelope <= 256 KB
        const val READBACK_VERIFIED_MARKER = "READBACK_VERIFIED"

        fun computeArchiveEligibleAt(
            createdAt: Long,
            lastContentModifiedAt: Long = createdAt,
            retentionDays: Int = CloudStorageUsage.MIN_RETENTION_DAYS
        ): Long {
            if (retentionDays == CloudStorageUsage.RETENTION_NEVER_DAYS) return Long.MAX_VALUE
            val safeDays = retentionDays.coerceAtLeast(CloudStorageUsage.MIN_RETENTION_DAYS).toLong()
            val basis = maxOf(createdAt, lastContentModifiedAt)
            return basis + safeDays * DAY_MS
        }

        fun formatRemainingDuration(remainingMs: Long): String {
            if (remainingMs <= 0L) return "0h"
            if (remainingMs == Long.MAX_VALUE) return "Indefinite"
            val totalHours = (remainingMs + 3_599_999L) / 3_600_000L
            val days = totalHours / 24L
            val hours = totalHours % 24L
            return if (days > 0L) "${days}d ${hours}h" else "${hours}h"
        }

        val EXCLUDED_MEDIA_EXTENSIONS = setOf(
            "mp4", "mkv", "avi", "mov", "webm", "3gp",
            "mp3", "wav", "m4a", "aac", "flac", "ogg",
            "jpg", "jpeg", "png", "webp", "heic", "gif", "bmp", "raw"
        )
        val DEFAULT_ALLOWED_SOURCE_TYPES: Set<DataSourceType> = setOf(DataSourceType.FILE)
    }
}
