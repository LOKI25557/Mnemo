package com.mnemo.connectors.notifications

import java.security.MessageDigest
import java.util.Locale

enum class NotificationCategory {
    MESSAGES,
    PROMOTIONS,
    ALERTS,
    OTHER
}

data class NotificationFilterConfig(
    val allowlistPackages: Set<String> = emptySet(),
    val denylistPackages: Set<String> = DEFAULT_DENYLIST_PACKAGES,
    val excludeSensitive: Boolean = true,
    val excludePromotions: Boolean = true
) {
    companion object {
        val DEFAULT_DENYLIST_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.google.android.gms",
            "com.android.providers.downloads",
            "com.android.vending"
        )
    }
}

sealed class NotificationFilterDecision {
    data object Allow : NotificationFilterDecision()
    data class Reject(val reason: String) : NotificationFilterDecision()
}

/**
 * Pure filtering, sensitive-data exclusion, and SHA-256 deduplication policy
 * for on-device notification indexing.
 */
object NotificationFilterPolicy {

    private val sensitiveKeywords = listOf(
        "otp",
        "one-time password",
        "one time password",
        "verification code",
        "security code",
        "passcode",
        "2fa",
        "two-factor",
        "cvv",
        "mpin",
        "upi pin",
        "atm pin",
        "password reset",
        "login code",
        "auth code",
        "do not share this code",
        "never share this",
        "account balance",
        "a/c xx",
        "debited by",
        "credited with"
    )

    private val otpCodePattern = Regex(
        "\\b(?:otp|code|pin|verification|passcode)\\b.{0,24}\\b\\d{4,8}\\b|\\b\\d{4,8}\\b.{0,20}\\b(?:otp|code|pin|valid for)\\b",
        RegexOption.IGNORE_CASE
    )

    private val cardNumberPattern = Regex("\\b(?:\\d[ -]?){13,19}\\b")

    fun evaluate(
        packageName: String,
        title: String,
        text: String,
        config: NotificationFilterConfig
    ): NotificationFilterDecision {
        val pkg = packageName.trim()
        if (pkg.isBlank()) {
            return NotificationFilterDecision.Reject("empty_package")
        }
        if (config.denylistPackages.contains(pkg)) {
            return NotificationFilterDecision.Reject("package_denied")
        }
        if (config.allowlistPackages.isNotEmpty() && !config.allowlistPackages.contains(pkg)) {
            return NotificationFilterDecision.Reject("not_in_allowlist")
        }

        val combined = "$title $text".trim()
        if (combined.isBlank()) {
            return NotificationFilterDecision.Reject("empty_content")
        }

        if (config.excludeSensitive && isSensitiveContent(combined)) {
            return NotificationFilterDecision.Reject("sensitive_filtered")
        }

        val category = classifyCategory(pkg, title, text)
        if (config.excludePromotions && category == NotificationCategory.PROMOTIONS) {
            return NotificationFilterDecision.Reject("promotion_filtered")
        }

        return NotificationFilterDecision.Allow
    }

    fun classifyCategory(packageName: String, title: String, text: String): NotificationCategory {
        val pkgLower = packageName.lowercase(Locale.ROOT)
        val bodyLower = "$title $text".lowercase(Locale.ROOT)

        if (promoKeywords.any { bodyLower.contains(it) }) {
            return NotificationCategory.PROMOTIONS
        }
        if (pkgLower.contains("whatsapp") ||
            pkgLower.contains("telegram") ||
            pkgLower.contains("messaging") ||
            pkgLower.contains("mms") ||
            pkgLower.contains("signal") ||
            pkgLower.contains("instagram") ||
            pkgLower.contains("orca") ||
            pkgLower.contains("slack") ||
            pkgLower.contains("teams") ||
            pkgLower.contains("discord") ||
            pkgLower.contains("gm")
        ) {
            return NotificationCategory.MESSAGES
        }
        if (pkgLower.contains("calendar") || pkgLower.contains("clock") || pkgLower.contains("reminder")) {
            return NotificationCategory.ALERTS
        }
        return NotificationCategory.OTHER
    }

    private val promoKeywords = listOf(
        "flat 50% off",
        "limited time offer",
        "use promo code",
        "flash sale",
        "unsubscribe",
        "claim your reward",
        "exclusive deal",
        "shop now and save"
    )

    fun isSensitiveContent(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        if (sensitiveKeywords.any { lower.contains(it) }) {
            return true
        }
        if (otpCodePattern.containsMatchIn(text)) {
            return true
        }
        if (cardNumberPattern.containsMatchIn(text)) {
            return true
        }
        return false
    }

    fun computeDedupHash(packageName: String, sender: String, content: String): String {
        val normalized = "${packageName.trim().lowercase(Locale.ROOT)}|" +
            "${sender.trim().lowercase(Locale.ROOT)}|" +
            content.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
