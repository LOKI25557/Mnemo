package com.mnemo.app.feature.voice

import com.mnemo.app.feature.voice.provider.HybridSpeechRouter
import com.mnemo.app.feature.voice.provider.NetworkAvailabilityMonitor
import com.mnemo.app.feature.voice.provider.PrivacyDecision
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.app.feature.voice.provider.VoicePrivacyGateway
import com.mnemo.core.model.speech.SpeechSpeaker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class VoicePrivacyAndRoutingTest {

    private class FakeNetworkMonitor(initialOnline: Boolean) : NetworkAvailabilityMonitor {
        private val flow = MutableStateFlow(initialOnline)
        fun setOnline(online: Boolean) {
            flow.value = online
        }
        override fun isNetworkAvailable(): Boolean = flow.value
        override fun observeNetworkAvailable(): StateFlow<Boolean> = flow
    }

    private class RecordingSpeaker(private val fail: Boolean = false) : SpeechSpeaker {
        val spoken = mutableListOf<String>()
        var stopped = false
        override fun isAvailable(): Boolean = true
        override suspend fun speak(text: String) {
            if (fail) throw IOException("Simulated speaker failure")
            spoken.add(text)
        }
        override fun stop() {
            stopped = true
        }
    }

    private val gateway = VoicePrivacyGateway()

    @Test
    fun privacyGateway_blocksOtpPasswordsAndCards() {
        val otpDecision = gateway.evaluateTextSensitivity("Your verification code is 482910.", allowSensitivePersonalData = true)
        assertTrue(otpDecision is PrivacyDecision.Blocked)

        val passwordDecision = gateway.evaluateTextSensitivity("My wifi password is SecretPass2026", allowSensitivePersonalData = true)
        assertTrue(passwordDecision is PrivacyDecision.Blocked)

        val cardDecision = gateway.evaluateTextSensitivity("Card number 4532 1234 5678 9012", allowSensitivePersonalData = true)
        assertTrue(cardDecision is PrivacyDecision.Blocked)
    }

    @Test
    fun privacyGateway_unconditionallyBlocksPhoneEmailAndContactsEvenIfFlagTrue() {
        val blocked = gateway.evaluateTextSensitivity("Rahul's phone is +91 9876543210", allowSensitivePersonalData = false)
        assertTrue(blocked is PrivacyDecision.Blocked)

        val stillBlocked = gateway.evaluateTextSensitivity("Rahul's phone is +91 9876543210", allowSensitivePersonalData = true)
        assertTrue(stillBlocked is PrivacyDecision.Blocked)

        val emailBlocked = gateway.evaluateTextSensitivity("Send report to rahul@company.com", allowSensitivePersonalData = true)
        assertTrue(emailBlocked is PrivacyDecision.Blocked)
    }

    @Test
    fun privacyGateway_blocksOfflineFlavorAndMissingConsent() {
        val consent = VoiceConsentManager(context = null, prefs = null).apply {
            setVoiceMode(VoiceMode.ENHANCED_ELEVENLABS)
            setCloudTtsConsent(true)
        }

        val offlineBuildDecision = gateway.evaluateForCloudTts(
            text = "Hello there",
            preferences = consent.state.value,
            isNetworkAvailable = true,
            isHybridFlavor = false
        )
        assertTrue(offlineBuildDecision is PrivacyDecision.Blocked)

        consent.setCloudTtsConsent(false)
        val noConsentDecision = gateway.evaluateForCloudTts(
            text = "Hello there",
            preferences = consent.state.value,
            isNetworkAvailable = true,
            isHybridFlavor = true
        )
        assertTrue(noConsentDecision is PrivacyDecision.Blocked)
    }

    @Test
    fun hybridSpeechRouter_usesCloudWhenConsentedOnlineAndSafe() = runTest {
        val offline = RecordingSpeaker()
        val cloud = RecordingSpeaker()
        val net = FakeNetworkMonitor(true)
        val consent = VoiceConsentManager(context = null, prefs = null).apply {
            setVoiceMode(VoiceMode.ENHANCED_ELEVENLABS)
            setCloudTtsConsent(true)
        }
        val router = HybridSpeechRouter(
            offlineSpeaker = offline,
            cloudSpeaker = cloud,
            consentManager = consent,
            networkMonitor = net,
            privacyGateway = gateway,
            isHybridFlavor = true
        )

        router.speak("Good morning! You have two meetings today.")

        assertEquals(listOf("Good morning! You have two meetings today."), cloud.spoken)
        assertTrue(offline.spoken.isEmpty())
        assertTrue(router.routeStatus.value.isCloudActive)
        assertEquals(1, consent.cloudActivityLog.value.size)
        assertEquals("SUCCESS", consent.cloudActivityLog.value.first().status)
    }

    @Test
    fun hybridSpeechRouter_fallsBackToOfflineOnNetworkLossOrCloudError() = runTest {
        val offline = RecordingSpeaker()
        val failingCloud = RecordingSpeaker(fail = true)
        val net = FakeNetworkMonitor(true)
        val consent = VoiceConsentManager(context = null, prefs = null).apply {
            setVoiceMode(VoiceMode.ENHANCED_ELEVENLABS)
            setCloudTtsConsent(true)
            setAutoFallbackToOffline(true)
        }
        val router = HybridSpeechRouter(
            offlineSpeaker = offline,
            cloudSpeaker = failingCloud,
            consentManager = consent,
            networkMonitor = net,
            privacyGateway = gateway,
            isHybridFlavor = true
        )

        router.speak("Meeting starts at 3 PM.")
        assertEquals(listOf("Meeting starts at 3 PM."), offline.spoken)
        assertFalse(router.routeStatus.value.isCloudActive)
        assertEquals("ERROR_FALLBACK", consent.cloudActivityLog.value.first().status)

        // Now go offline
        net.setOnline(false)
        router.speak("Second offline check.")
        assertEquals(2, offline.spoken.size)
    }

    @Test
    fun hybridSpeechRouter_routesSensitiveTextLocallyEvenInEnhancedMode() = runTest {
        val offline = RecordingSpeaker()
        val cloud = RecordingSpeaker()
        val net = FakeNetworkMonitor(true)
        val consent = VoiceConsentManager(context = null, prefs = null).apply {
            setVoiceMode(VoiceMode.ENHANCED_ELEVENLABS)
            setCloudTtsConsent(true)
        }
        val router = HybridSpeechRouter(
            offlineSpeaker = offline,
            cloudSpeaker = cloud,
            consentManager = consent,
            networkMonitor = net,
            privacyGateway = gateway,
            isHybridFlavor = true
        )

        router.speak("Your OTP verification code is 991234.")
        assertTrue(cloud.spoken.isEmpty())
        assertEquals(listOf("Your OTP verification code is 991234."), offline.spoken)
    }
}
