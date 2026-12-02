package com.mnemo.core.model.privacy

import com.mnemo.core.model.DataSourceType

/**
 * Sensitivity tier ordered from highest restriction (0) to lowest restriction (4).
 * Taint propagation takes the lowest ordinal (highest severity).
 */
enum class SensitivityLevel(val rank: Int) {
    /** Authentication secrets: OTPs, PINs, CVVs, passwords, bearer tokens. Must be discarded immediately. */
    CRITICAL(4),

    /** Banking, medical, identity, private emails/messages, personal contacts. Private Memory Vault only. */
    CONFIDENTIAL(3),

    /** Personal notes or documents kept local by default unless explicitly reviewed. */
    GENERAL_PRIVATE(2),

    /** Unclassified content safely treated as non-cloud-eligible local data until verified. */
    UNKNOWN(2),

    /** Non-sensitive informational record explicitly cleared for optional future archiving when user-approved. */
    CLOUD_ELIGIBLE(0);

    companion object {
        fun maxSeverity(vararg levels: SensitivityLevel): SensitivityLevel {
            if (levels.isEmpty()) return UNKNOWN
            return levels.maxByOrNull { it.rank } ?: UNKNOWN
        }

        fun fromStorageName(raw: String?): SensitivityLevel {
            if (raw.isNullOrBlank()) return GENERAL_PRIVATE
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GENERAL_PRIVATE
        }
    }
}

/**
 * Synchronization lifecycle state for Temporary General Memory records.
 * When no cloud provider is active, records stay in [LOCAL_ONLY] or [NOT_APPROVED].
 */
enum class SyncState {
    LOCAL_ONLY,
    NOT_APPROVED,
    PENDING_SYNC,
    SYNCING,
    SYNCED,
    SYNC_FAILED;

    companion object {
        fun fromStorageName(raw: String?): SyncState {
            if (raw.isNullOrBlank()) return LOCAL_ONLY
            return entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LOCAL_ONLY
        }
    }
}

enum class ClassificationSignal {
    RULE_KEYWORD,
    PATTERN_REGEX,
    LUHN_CARD,
    SOURCE_APP_RISK,
    CONTEXTUAL,
    USER_MANUAL
}

enum class PrivacyAction {
    DISCARD_SECRET,
    STORE_PRIVATE_VAULT,
    STORE_TEMPORARY_LOCAL
}

enum class PrivacyTier {
    CRITICAL,
    CONFIDENTIAL,
    PRIVATE,
    SENSITIVE,
    UNKNOWN,
    NON_SENSITIVE;

    companion object {
        fun fromSensitivity(level: SensitivityLevel, hasPersonalSignals: Boolean = false): PrivacyTier = when (level) {
            SensitivityLevel.CRITICAL -> CRITICAL
            SensitivityLevel.CONFIDENTIAL -> CONFIDENTIAL
            SensitivityLevel.GENERAL_PRIVATE -> if (hasPersonalSignals) SENSITIVE else PRIVATE
            SensitivityLevel.UNKNOWN -> UNKNOWN
            SensitivityLevel.CLOUD_ELIGIBLE -> NON_SENSITIVE
        }
    }
}

data class PrivacyEvaluationResult(
    val sensitivityLevel: SensitivityLevel,
    val action: PrivacyAction,
    val reasons: List<String>,
    val matchedSignals: Set<ClassificationSignal>,
    val containsCriticalSecret: Boolean,
    val allowExternalAi: Boolean,
    val allowCloudArchive: Boolean,
    val redactedPreview: String,
    val classificationConfidence: Float = if (sensitivityLevel == SensitivityLevel.UNKNOWN) 0.0f else 0.95f,
    val privacyPolicyVersion: Int = CURRENT_POLICY_VERSION
) {
    val privacyTier: PrivacyTier
        get() = PrivacyTier.fromSensitivity(
            sensitivityLevel,
            hasPersonalSignals = reasons.any { it.contains("phone", true) || it.contains("email", true) || it.contains("address", true) }
        )

    val isPrivateOnly: Boolean
        get() = sensitivityLevel == SensitivityLevel.CRITICAL ||
            sensitivityLevel == SensitivityLevel.CONFIDENTIAL ||
            sensitivityLevel == SensitivityLevel.GENERAL_PRIVATE ||
            sensitivityLevel == SensitivityLevel.UNKNOWN

    companion object {
        const val CURRENT_POLICY_VERSION = 2
    }
}

/**
 * Centralized Privacy Shield contract enforced prior to persistence, indexing,
 * embedding generation, caching, logging, or external AI handoff.
 */
interface PrivacyShieldPolicy {
    fun evaluate(
        text: String,
        title: String = "",
        sourceType: DataSourceType? = null,
        sourcePackage: String? = null,
        isMarkedPrivateByUser: Boolean = false,
        isApprovedForCloud: Boolean = false
    ): PrivacyEvaluationResult

    fun propagateTaint(vararg levels: SensitivityLevel): SensitivityLevel =
        SensitivityLevel.maxSeverity(*levels)
}
