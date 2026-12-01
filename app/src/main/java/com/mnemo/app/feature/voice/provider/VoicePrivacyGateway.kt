package com.mnemo.app.feature.voice.provider

/**
 * Result of classifying text before sending it to a cloud voice provider.
 */
sealed class PrivacyDecision {
    data class Allowed(val sanitizedText: String) : PrivacyDecision()
    data class Blocked(val reason: String) : PrivacyDecision()
}

/**
 * Privacy gateway enforcing consent, network policy, data minimization, and sensitive payload blocking
 * before any text leaves the device for ElevenLabs TTS or Conversational AI.
 */
class VoicePrivacyGateway {

    private val otpOrPinRegex = Regex(
        """\b(?:otp|one[- ]time|verification code|auth code|passcode|pin|cvv|mpin)\b.{0,24}\b\d{3,8}\b""",
        RegexOption.IGNORE_CASE
    )
    private val secretRegex = Regex(
        """\b(?:password|secret|api[-_ ]?key|bearer|private key|token)\s*[:=is]+\s*\S+""",
        RegexOption.IGNORE_CASE
    )
    private val cardDigitsRegex = Regex("""\b(?:\d[ -]*?){13,19}\b""")
    private val bankTermsRegex = Regex(
        """\b(?:ifsc|iban|swift|routing number|account number|aadhaar|pan card|ssn)\b""",
        RegexOption.IGNORE_CASE
    )

    fun evaluateForCloudTts(
        text: String,
        preferences: VoicePreferencesState,
        isNetworkAvailable: Boolean,
        isHybridFlavor: Boolean
    ): PrivacyDecision {
        if (!isHybridFlavor) {
            return PrivacyDecision.Blocked("Offline build prohibits all cloud speech requests.")
        }
        if (preferences.voiceMode != VoiceMode.ENHANCED_ELEVENLABS) {
            return PrivacyDecision.Blocked("Enhanced voice mode is not active.")
        }
        if (!preferences.hasCloudTtsConsent) {
            return PrivacyDecision.Blocked("User has not granted cloud speech consent.")
        }
        if (!isNetworkAvailable) {
            return PrivacyDecision.Blocked("No active network connection.")
        }
        return evaluateTextSensitivity(text, preferences.allowSensitiveCloudSpeech)
    }

    fun evaluateTextSensitivity(
        text: String,
        allowSensitivePersonalData: Boolean = false
    ): PrivacyDecision {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return PrivacyDecision.Blocked("Text is empty.")
        }

        // Hard-blocked regardless of user toggle: OTPs, credentials, payment cards, bank identifiers
        if (otpOrPinRegex.containsMatchIn(trimmed)) {
            return PrivacyDecision.Blocked("Contains OTP or verification code — restricted to offline speech.")
        }
        if (secretRegex.containsMatchIn(trimmed)) {
            return PrivacyDecision.Blocked("Contains password, token, or secret credential — restricted to offline speech.")
        }
        if (cardDigitsRegex.containsMatchIn(trimmed)) {
            return PrivacyDecision.Blocked("Contains potential payment card number — restricted to offline speech.")
        }
        if (bankTermsRegex.containsMatchIn(trimmed)) {
            return PrivacyDecision.Blocked("Contains sensitive financial or government ID data — restricted to offline speech.")
        }

        // Personal contact/phone/email dumps require explicit sensitive speech opt-in
        val phoneOrEmailRegex = Regex("""(\+\d{1,3}[\s-]?\d{6,12}|\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b)""")
        if (!allowSensitivePersonalData && phoneOrEmailRegex.containsMatchIn(trimmed)) {
            return PrivacyDecision.Blocked(
                "Contains personal contact info (phone/email). Enable 'Allow sensitive info in cloud voice' or use offline TTS."
            )
        }

        // Minimize payload length sent to cloud
        val minimized = if (trimmed.length > ElevenLabsConfig.MAX_TTS_TEXT_LENGTH) {
            trimmed.take(ElevenLabsConfig.MAX_TTS_TEXT_LENGTH - 3) + "..."
        } else {
            trimmed
        }
        return PrivacyDecision.Allowed(minimized)
    }
}
