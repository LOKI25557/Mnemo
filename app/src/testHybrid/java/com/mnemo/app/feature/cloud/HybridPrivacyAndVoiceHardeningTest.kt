package com.mnemo.app.feature.cloud

import com.mnemo.app.BuildConfig
import com.mnemo.app.feature.settings.AppPreferencesManager
import com.mnemo.app.feature.voice.provider.HybridSpeechRouter
import com.mnemo.app.feature.voice.provider.NetworkAvailabilityMonitor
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

class HybridPrivacyAndVoiceHardeningTest {

    private class FakeNetwork(online: Boolean) : NetworkAvailabilityMonitor {
        private val flow = MutableStateFlow(online)
        override fun isNetworkAvailable(): Boolean = flow.value
        override fun observeNetworkAvailable(): StateFlow<Boolean> = flow
    }

    private class RecordingSpeaker(private val failStatus: Int? = null) : SpeechSpeaker {
        val spoken = mutableListOf<String>()
        override fun isAvailable(): Boolean = true
        override suspend fun speak(text: String) {
            if (failStatus != null) throw IOException("HTTP_$failStatus")
            spoken.add(text)
        }
        override fun stop() = Unit
    }

    @Test
    fun buildConfig_neverBakesElevenLabsCredentials() {
        assertTrue("ELEVENLABS_API_KEY must be empty in BuildConfig", BuildConfig.ELEVENLABS_API_KEY.isEmpty())
        assertTrue("ELEVENLABS_AGENT_ID must be empty in BuildConfig", BuildConfig.ELEVENLABS_AGENT_ID.isEmpty())
        assertTrue("ELEVENLABS_PROXY_TOKEN must be empty in BuildConfig", BuildConfig.ELEVENLABS_PROXY_TOKEN.isEmpty())
    }

    @Test
    fun voiceConsentManager_defaultsToOfflinePrivateModeAndNoCloudConsents() {
        val consent = VoiceConsentManager(context = null, prefs = null)
        assertEquals(VoiceMode.PRIVATE_OFFLINE, consent.state.value.voiceMode)
        assertFalse(consent.isCloudTtsConfigured())
    }

    @Test
    fun preferencesManager_enforcesStrictDefaultsAndMinimum7DayRetention() {
        val prefs = AppPreferencesManager()
        assertFalse(prefs.state.value.isCloudArchivingEnabled)
        assertFalse(prefs.state.value.isCloudObservabilityEnabled)
        assertFalse(prefs.state.value.isStorageOptimizationPruneEnabled)
        assertTrue(prefs.state.value.dataRetentionDays >= 7)

        prefs.setDataRetentionDays(1)
        assertEquals(7, prefs.state.value.dataRetentionDays)

        prefs.setDataRetentionDays(0)
        assertEquals(7, prefs.state.value.dataRetentionDays)

        prefs.setDataRetentionDays(-1)
        assertEquals(-1, prefs.state.value.dataRetentionDays)

        prefs.advanceTrustedClock(1_760_000_000_000L)
        prefs.advanceTrustedClock(1_750_000_000_000L)
        assertEquals(1_760_000_000_000L, prefs.state.value.lastTrustedClockMs)

        prefs.saveUserProfile("+91 9876543210", "lokesh@example.com", "Lokesh")
        assertTrue(prefs.state.value.isProfileLoggedIn)
        assertEquals("+91 9876543210", prefs.state.value.userPhoneNumber)
        assertEquals("lokesh@example.com", prefs.state.value.userEmail)
        assertEquals("Lokesh", prefs.state.value.userNickname)

        prefs.setManualOfflineOverride(true)
        assertTrue(prefs.state.value.isManualOfflineOverride)
        prefs.setManualOfflineOverride(false)
        assertFalse(prefs.state.value.isManualOfflineOverride)
    }

    @Test
    fun hybridSpeechRouter_fallsBackToOfflineTtsOnElevenLabs401Failure() = runTest {
        val offline = RecordingSpeaker()
        val failing401Cloud = RecordingSpeaker(failStatus = 401)
        val consent = VoiceConsentManager(context = null, prefs = null).apply {
            setVoiceMode(VoiceMode.ENHANCED_ELEVENLABS)
            setCloudTtsConsent(true)
            setAutoFallbackToOffline(true)
        }
        val router = HybridSpeechRouter(
            offlineSpeaker = offline,
            cloudSpeaker = failing401Cloud,
            consentManager = consent,
            networkMonitor = FakeNetwork(true),
            privacyGateway = VoicePrivacyGateway(),
            isHybridFlavor = true
        )

        router.speak("Your weekly summary is ready.")

        assertEquals(listOf("Your weekly summary is ready."), offline.spoken)
        assertFalse(router.routeStatus.value.isCloudActive)
        assertEquals("ERROR_FALLBACK", consent.cloudActivityLog.value.first().status)
    }
}
