package com.mnemo.app.feature.voice.provider

import com.mnemo.core.model.AssistantResult
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.privacy.SensitivityLevel
import com.mnemo.core.security.MnemoPrivacyShield

/**
 * Result of classifying text or structured results before sending to a cloud voice provider.
 */
sealed class PrivacyDecision {
    data class Allowed(val sanitizedText: String) : PrivacyDecision()
    data class Blocked(val reason: String) : PrivacyDecision()
}

/**
 * Privacy gateway enforcing strict non-leakage policies:
 * Confidential data, private vault records, contacts, phone numbers, emails,
 * messages, calendar details, OTPs, and passwords must NEVER be sent to ElevenLabs.
 */
class VoicePrivacyGateway(
    private val privacyShield: MnemoPrivacyShield = MnemoPrivacyShield()
) {

    fun evaluateForCloudTts(
        text: String,
        preferences: VoicePreferencesState,
        isNetworkAvailable: Boolean,
        isHybridFlavor: Boolean
    ): PrivacyDecision {
        if (!isHybridFlavor) {
            return PrivacyDecision.Blocked("Offline build prohibits all cloud speech requests.")
        }
        if (preferences.voiceMode == VoiceMode.PRIVATE_OFFLINE) {
            return PrivacyDecision.Blocked("Private offline voice mode is active.")
        }
        if (!preferences.hasCloudTtsConsent) {
            return PrivacyDecision.Blocked("User has not granted cloud speech consent.")
        }
        if (!isNetworkAvailable) {
            return PrivacyDecision.Blocked("No active network connection.")
        }
        return evaluateTextSensitivity(text, allowSensitivePersonalData = false)
    }

    fun evaluateForCloudStt(
        preferences: VoicePreferencesState,
        isNetworkAvailable: Boolean,
        isHybridFlavor: Boolean
    ): PrivacyDecision {
        if (!isHybridFlavor) {
            return PrivacyDecision.Blocked("Offline build uses local Vosk STT only.")
        }
        if (preferences.voiceMode == VoiceMode.PRIVATE_OFFLINE) {
            return PrivacyDecision.Blocked("Private offline voice mode uses local Vosk STT.")
        }
        if (!preferences.hasCloudSttConsent) {
            return PrivacyDecision.Blocked("User has not opted in to ElevenLabs Cloud STT.")
        }
        if (!isNetworkAvailable) {
            return PrivacyDecision.Blocked("No active network connection.")
        }
        return PrivacyDecision.Allowed("Cloud STT authorized.")
    }

    /**
     * Evaluates an [AssistantResult] before returning it over a remote Conversational AI tool call.
     * Any personal contact, message, email, call log, calendar detail, photo, or confidential item
     * is unconditionally blocked from leaving the device.
     */
    fun evaluateAssistantResultForCloud(result: AssistantResult): PrivacyDecision {
        val sensitiveSources = result.sources.any { src ->
            src.sourceType in PRIVATE_PERSONAL_SOURCES
        } || result.data.any { item ->
            item.sourceType in PRIVATE_PERSONAL_SOURCES
        }

        if (sensitiveSources) {
            return PrivacyDecision.Blocked(
                "Personal contacts, messages, emails, call logs, photos, and calendar data stay strictly on-device."
            )
        }

        if (result.data.isNotEmpty()) {
            val highestTaint = privacyShield.propagateSensitivity(result.data)
            if (highestTaint != SensitivityLevel.CLOUD_ELIGIBLE) {
                return PrivacyDecision.Blocked(
                    "Record sensitivity ($highestTaint) requires on-device privacy isolation."
                )
            }
        }

        return evaluateTextSensitivity(result.message, allowSensitivePersonalData = false)
    }

    fun evaluateTextSensitivity(
        text: String,
        @Suppress("UNUSED_PARAMETER") allowSensitivePersonalData: Boolean = false
    ): PrivacyDecision {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return PrivacyDecision.Blocked("Text is empty.")
        }

        val eval = privacyShield.evaluate(text = trimmed)
        if (eval.containsCriticalSecret) {
            return PrivacyDecision.Blocked("Contains OTP, password, token, or payment card — blocked from cloud.")
        }
        if (eval.sensitivityLevel == SensitivityLevel.CONFIDENTIAL ||
            eval.sensitivityLevel == SensitivityLevel.GENERAL_PRIVATE && eval.reasons.any {
                it.contains("phone", ignoreCase = true) || it.contains("email", ignoreCase = true)
            }
        ) {
            return PrivacyDecision.Blocked(eval.reasons.firstOrNull() ?: "Confidential or personal data stays local.")
        }

        val minimized = if (trimmed.length > ElevenLabsConfig.MAX_TTS_TEXT_LENGTH) {
            trimmed.take(ElevenLabsConfig.MAX_TTS_TEXT_LENGTH - 3) + "..."
        } else {
            trimmed
        }
        return PrivacyDecision.Allowed(minimized)
    }

    companion object {
        private val PRIVATE_PERSONAL_SOURCES = setOf(
            DataSourceType.CONTACT,
            DataSourceType.CALL_LOG,
            DataSourceType.MESSAGE,
            DataSourceType.EMAIL,
            DataSourceType.CALENDAR,
            DataSourceType.PHOTO_ALBUM
        )
    }
}
