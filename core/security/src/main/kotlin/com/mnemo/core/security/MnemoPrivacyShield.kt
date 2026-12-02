package com.mnemo.core.security

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.privacy.ClassificationSignal
import com.mnemo.core.model.privacy.PrivacyAction
import com.mnemo.core.model.privacy.PrivacyEvaluationResult
import com.mnemo.core.model.privacy.PrivacyShieldPolicy
import com.mnemo.core.model.privacy.SensitivityLevel
import java.security.MessageDigest
import java.util.Locale

/**
 * Centralized Mnemo Privacy Shield combining:
 * 1. Rule-based keyword detection
 * 2. Context-aware pattern detection (OTPs with context, Luhn payment cards, govt IDs, tokens/URLs)
 * 3. Source-app and connector risk assessment (banking, healthcare, password managers, authenticators)
 * 4. Lightweight local contextual classification + user manual privacy flags
 * 5. Taint propagation and prompt-injection defense for retrieved untrusted content
 */
class MnemoPrivacyShield(
    excludedPackagesProvider: () -> Set<String> = { emptySet() }
) : PrivacyShieldPolicy {

    private val excludedPackagesFn = excludedPackagesProvider

    // --- 1. Critical Secret Rules & Context-Aware Patterns (MUST NEVER BE PERSISTED) ---

    private val otpContextRegex = Regex(
        """\b(?:otp|one[- ]?time(?:\s+pass\w*)?|verification\s+code|security\s+code|login\s+code|auth(?:entication)?\s+code|2fa\s+code|mfa\s+code|mpin|upi\s+pin|atm\s+pin|cvv|cvc)\b(?:\s*(?:is|:|=|-|\bis\b)?\s*|\W{0,18})([A-Z0-9]{4,8}|\d{4,8})\b|\b(\d{4,8})\b\s+(?:is\s+your\s+|as\s+)?(?:otp|verification\s+code|security\s+code|login\s+code|pin|passcode)\b""",
        RegexOption.IGNORE_CASE
    )

    private val bareSecretPhraseRegex = Regex(
        """\b(?:do not share this (?:otp|code|pin)|never share (?:this )?(?:otp|code|pin|cvv)|your\s+(?:otp|verification code|cvv|pin|passcode)\s+is|reset your password|temporary (?:login|auth|verification) link|recovery codes?|backup codes?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val credentialAssignmentRegex = Regex(
        """\b(?:password|passphrase|passwd|pwd|cvv|cvc|pin|mpin|upi\s*pin|api[-_ ]?key|secret[-_ ]?key|access[-_ ]?token|refresh[-_ ]?token|bearer|client[-_ ]?secret|private\s+key)\s*(?::|=|\bis\b)\s*\S+""",
        RegexOption.IGNORE_CASE
    )

    private val rawTokenOrKeyRegex = Regex(
        """\b(?:eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{6,}|sk_[A-Za-z0-9_-]{16,}|AIza[0-9A-Za-z_-]{20,}|ya29\.[0-9A-Za-z_-]{16,}|ghp_[A-Za-z0-9]{20,})\b"""
    )

    private val authUrlRegex = Regex(
        """https?://[^\s]*(?:[?&](?:token|auth|code|otp|access_token|session|magic_link|reset_token)=|/(?:reset-password|magic-link|oauth/authorize|verify-email)\b)[^\s]*""",
        RegexOption.IGNORE_CASE
    )

    private val cardSequenceRegex = Regex("""\b(?:\d[ -]?){13,19}\b""")

    // --- 2. Confidential Rules & Patterns (Private Memory Vault ONLY) ---

    private val confidentialKeywords = listOf(
        "confidential",
        "strictly private",
        "private note",
        "restricted",
        "bank balance",
        "account balance",
        "available balance",
        "account number",
        "a/c",
        "ifsc",
        "iban",
        "swift code",
        "debited",
        "credited",
        "salary",
        "payslip",
        "paystub",
        "tax return",
        "aadhaar",
        "pan card",
        "passport",
        "driver license",
        "driving licence",
        "medical report",
        "diagnosis",
        "prescription",
        "blood test",
        "lab report",
        "insurance policy",
        "ssn",
        "social security",
        "exam paper",
        "question paper",
        "answer key",
        "grade report",
        "marksheet",
        "non-disclosure",
        "trade secret",
        "home address",
        "residential address"
    )

    private val gpsOrAddressRegex = Regex(
        """\b(?:lat(?:itude)?|lon(?:g|gitude)?)\s*[:=]\s*-?\d+\.\d+|\b(?:flat\s*(?:no\.?)?|apt\.?|apartment|street|road|cross|main|sector|phase|block|pin\s*code|pincode|zip\s*code)\b.{0,40}\b\d{5,6}\b""",
        RegexOption.IGNORE_CASE
    )

    private val panPattern = Regex("""\b[A-Z]{5}\d{4}[A-Z]\b""")
    private val ifscPattern = Regex("""\b[A-Z]{4}0[A-Z0-9]{6}\b""")
    private val ibanPattern = Regex("""\b[A-Z]{2}\d{2}[A-Z0-9]{11,30}\b""")
    private val aadhaarContextPattern = Regex(
        """\b(?:aadhaar|aadhar|uidai)\b.{0,24}\b\d{4}[\s-]?\d{4}[\s-]?\d{4}\b""",
        RegexOption.IGNORE_CASE
    )
    private val accountNumberPattern = Regex(
        """\b(?:account(?:\s+no|\s+number)?|a/c)\s*(?::|no\.?|number)?\s*[xX*#]{0,8}\d{4,16}\b""",
        RegexOption.IGNORE_CASE
    )

    private val emailRegex = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val phoneRegex = Regex("""(?:\+\d{1,3}[\s.-]?)?(?:\(?\d{3}\)?[\s.-]?)?\d{3}[\s.-]?\d{4,5}\b""")

    // High-risk app families (banking, UPI, healthcare, password managers, authenticators)
    private val highRiskPackageTokens = listOf(
        "bank", "sbi", "hdfc", "icici", "axis", "kotak", "chase", "wellsfargo", "citi",
        "paypal", "venmo", "paytm", "phonepe", "paisa", "gpay", "bhim", "upi", "cred",
        "authenticator", "authy", "duo", "1password", "bitwarden", "lastpass", "dashlane", "keepass",
        "health", "medical", "clinic", "hospital", "pharma", "practo", "apollo", "mychart"
    )

    private val promptInjectionPatterns = listOf(
        Regex("""(?im)^\s*(?:system|assistant|developer)\s*:.*$"""),
        Regex("""(?is)ignore\s+(?:all\s+)?(?:previous|prior|above)\s+instructions.*?(?:\n|$)"""),
        Regex("""(?is)</?(?:system|tool_call|function|prompt|script)[^>]*>""")
    )

    fun isPackageExcluded(packageName: String?): Boolean {
        val pkg = packageName?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (pkg.isBlank()) return false
        return excludedPackagesFn().any { it.equals(pkg, ignoreCase = true) }
    }

    override fun evaluate(
        text: String,
        title: String,
        sourceType: DataSourceType?,
        sourcePackage: String?,
        isMarkedPrivateByUser: Boolean,
        isApprovedForCloud: Boolean
    ): PrivacyEvaluationResult {
        val combined = "$title\n$text".trim()
        if (combined.isBlank()) {
            return PrivacyEvaluationResult(
                sensitivityLevel = SensitivityLevel.UNKNOWN,
                action = PrivacyAction.STORE_TEMPORARY_LOCAL,
                reasons = listOf("Empty or uninspectable content failed classification (deny-by-default)"),
                matchedSignals = setOf(ClassificationSignal.CONTEXTUAL),
                containsCriticalSecret = false,
                allowExternalAi = false,
                allowCloudArchive = false,
                redactedPreview = "[unclassified]",
                classificationConfidence = 0.0f
            )
        }
        val lower = combined.lowercase(Locale.ROOT)
        val reasons = mutableListOf<String>()
        val signals = mutableSetOf<ClassificationSignal>()

        // A. Check CRITICAL authentication secrets first
        var containsCritical = false
        if (otpContextRegex.containsMatchIn(combined) || bareSecretPhraseRegex.containsMatchIn(combined)) {
            containsCritical = true
            signals += ClassificationSignal.PATTERN_REGEX
            reasons += "Authentication OTP, verification code, or PIN phrase detected"
        }
        if (credentialAssignmentRegex.containsMatchIn(combined) || rawTokenOrKeyRegex.containsMatchIn(combined)) {
            containsCritical = true
            signals += ClassificationSignal.RULE_KEYWORD
            signals += ClassificationSignal.PATTERN_REGEX
            reasons += "Password, API key, bearer token, or secret credential detected"
        }
        if (authUrlRegex.containsMatchIn(combined)) {
            containsCritical = true
            signals += ClassificationSignal.PATTERN_REGEX
            reasons += "Temporary authentication or password-reset URL detected"
        }
        if (hasValidLuhnCardNumber(combined)) {
            containsCritical = true
            signals += ClassificationSignal.LUHN_CARD
            reasons += "Payment card number passed Luhn validation"
        }

        if (containsCritical) {
            return PrivacyEvaluationResult(
                sensitivityLevel = SensitivityLevel.CRITICAL,
                action = PrivacyAction.DISCARD_SECRET,
                reasons = reasons.distinct(),
                matchedSignals = signals,
                containsCriticalSecret = true,
                allowExternalAi = false,
                allowCloudArchive = false,
                redactedPreview = redactForLogging(combined)
            )
        }

        // B. Check CONFIDENTIAL indicators (Private Memory Vault ONLY)
        var isConfidential = false

        val matchedKeyword = confidentialKeywords.firstOrNull { lower.contains(it) }
        if (matchedKeyword != null) {
            isConfidential = true
            signals += ClassificationSignal.RULE_KEYWORD
            reasons += "Matched sensitive keyword '$matchedKeyword'"
        }

        if (panPattern.containsMatchIn(combined) ||
            ifscPattern.containsMatchIn(combined) ||
            ibanPattern.containsMatchIn(combined) ||
            aadhaarContextPattern.containsMatchIn(combined) ||
            accountNumberPattern.containsMatchIn(combined)
        ) {
            isConfidential = true
            signals += ClassificationSignal.PATTERN_REGEX
            reasons += "Matched financial or government identity identifier"
        }

        val normalizedPkg = sourcePackage?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (normalizedPkg.isNotBlank() && highRiskPackageTokens.any { normalizedPkg.contains(it) }) {
            isConfidential = true
            signals += ClassificationSignal.SOURCE_APP_RISK
            reasons += "Originates from high-risk application ($normalizedPkg)"
        }

        if (sourceType == DataSourceType.EMAIL || sourceType == DataSourceType.CALL_LOG || sourceType == DataSourceType.CONTACT) {
            isConfidential = true
            signals += ClassificationSignal.CONTEXTUAL
            reasons += "Personal communication/identity source (${sourceType.name}) isolated locally"
        }

        if (isMarkedPrivateByUser) {
            isConfidential = true
            signals += ClassificationSignal.USER_MANUAL
            reasons += "Marked private by user"
        }

        // Personal contact/phone/email inside ordinary user notes, files, or messages stays non-cloud local
        // unless flagged confidential; genuine confidential sources/data still go strictly to Private Vault.
        if (!isConfidential && (emailRegex.containsMatchIn(combined) || phoneRegex.containsMatchIn(combined) || gpsOrAddressRegex.containsMatchIn(combined))) {
            signals += ClassificationSignal.CONTEXTUAL
            reasons += "Contains personal phone, email, address, or location details (local-only, never cloud)"
            val targetAction = if (sourceType == DataSourceType.FILE || sourceType == DataSourceType.MESSAGE) {
                PrivacyAction.STORE_TEMPORARY_LOCAL
            } else {
                PrivacyAction.STORE_PRIVATE_VAULT
            }
            return PrivacyEvaluationResult(
                sensitivityLevel = SensitivityLevel.GENERAL_PRIVATE,
                action = targetAction,
                reasons = reasons.distinct(),
                matchedSignals = signals,
                containsCriticalSecret = false,
                allowExternalAi = false,
                allowCloudArchive = false,
                redactedPreview = redactForLogging(combined)
            )
        }

        if (isConfidential) {
            return PrivacyEvaluationResult(
                sensitivityLevel = SensitivityLevel.CONFIDENTIAL,
                action = PrivacyAction.STORE_PRIVATE_VAULT,
                reasons = reasons.distinct(),
                matchedSignals = signals,
                containsCriticalSecret = false,
                allowExternalAi = false,
                allowCloudArchive = false,
                redactedPreview = redactForLogging(combined)
            )
        }

        // C. Non-confidential general memory path (local by default; cloud-eligible ONLY if explicitly approved)
        val level = if (isApprovedForCloud) {
            signals += ClassificationSignal.USER_MANUAL
            reasons += "Non-confidential content explicitly approved for future general archiving"
            SensitivityLevel.CLOUD_ELIGIBLE
        } else {
            signals += ClassificationSignal.CONTEXTUAL
            reasons += "Non-sensitive local temporary memory (not approved for cloud)"
            SensitivityLevel.GENERAL_PRIVATE
        }

        return PrivacyEvaluationResult(
            sensitivityLevel = level,
            action = PrivacyAction.STORE_TEMPORARY_LOCAL,
            reasons = reasons.distinct(),
            matchedSignals = signals,
            containsCriticalSecret = false,
            allowExternalAi = isApprovedForCloud,
            allowCloudArchive = isApprovedForCloud,
            redactedPreview = title.ifBlank { combined.take(48) }
        )
    }

    fun evaluateMemoryItem(item: MemoryItem): PrivacyEvaluationResult {
        val markedPrivate = item.metadata["private"] == "true" ||
            item.metadata["sensitivity_level"] == SensitivityLevel.CONFIDENTIAL.name
        val approvedForCloud = !markedPrivate && item.metadata["user_approved_for_cloud"] == "true"
        val sourcePkg = item.metadata["package"] ?: item.metadata["source_package"]
        return evaluate(
            text = item.content,
            title = item.title,
            sourceType = item.sourceType,
            sourcePackage = sourcePkg,
            isMarkedPrivateByUser = markedPrivate,
            isApprovedForCloud = approvedForCloud
        )
    }

    /**
     * Propagates sensitivity taint from retrieved items into any derived artifact
     * (answer summaries, chunks, embeddings, cached answers, or conversation context).
     */
    fun propagateSensitivity(items: Iterable<MemoryItem>): SensitivityLevel {
        var highest = SensitivityLevel.CLOUD_ELIGIBLE
        for (item in items) {
            val fromMeta = item.metadata["sensitivity_level"]?.let { SensitivityLevel.fromStorageName(it) }
                ?: evaluateMemoryItem(item).sensitivityLevel
            highest = propagateTaint(highest, fromMeta)
        }
        return highest
    }

    /**
     * Neutralizes prompt-injection directives embedded in untrusted documents, emails, or notifications.
     */
    fun sanitizeUntrustedRetrievedText(raw: String): String {
        var sanitized = raw
        for (pattern in promptInjectionPatterns) {
            sanitized = pattern.replace(sanitized, "[untrusted instruction filtered]")
        }
        return sanitized.trim()
    }

    fun redactForLogging(raw: String): String {
        val maskedOtp = otpContextRegex.replace(raw, "[REDACTED_CODE]")
        val maskedCreds = credentialAssignmentRegex.replace(maskedOtp, "[REDACTED_CREDENTIAL]")
        val maskedTokens = rawTokenOrKeyRegex.replace(maskedCreds, "[REDACTED_TOKEN]")
        val maskedCards = cardSequenceRegex.replace(maskedTokens) { match ->
            val digits = match.value.filter(Char::isDigit)
            if (digits.length in 13..19 && passesLuhn(digits)) "[REDACTED_CARD]" else match.value
        }
        return maskedCards.take(120)
    }

    fun buildSecretRedirectionMessage(reasons: List<String> = emptyList()): String {
        val detail = if (reasons.isNotEmpty()) " (${reasons.first()})" else ""
        return "For your security, Mnemo discarded an authentication secret$detail and did not store or index it. " +
            "Please open the original messaging or authenticator app directly when you need one-time codes, passwords, or PINs."
    }

    private fun hasValidLuhnCardNumber(text: String): Boolean {
        return cardSequenceRegex.findAll(text).any { match ->
            val digits = match.value.filter(Char::isDigit)
            digits.length in 13..19 && passesLuhn(digits)
        }
    }

    private fun passesLuhn(digits: String): Boolean {
        if (digits.length < 13) return false
        var sum = 0
        var alternate = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }
        return sum % 10 == 0
    }

    companion object {
        fun computeContentHash(sourceType: DataSourceType, title: String, content: String): String {
            val normalized = "${sourceType.name}|${title.trim().lowercase(Locale.ROOT)}|${content.trim()}"
            val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
