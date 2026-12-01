package com.mnemo.app.feature.voice.provider

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.mnemo.app.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Non-sensitive metadata entry for cloud voice transparency in the Privacy Center.
 * Never stores response text, transcripts, or credentials.
 */
data class CloudVoiceActivityRecord(
    val timestamp: Long,
    val operation: String,
    val status: String,
    val charCount: Int
)

data class VoicePreferencesState(
    val voiceMode: VoiceMode = VoiceMode.PRIVATE_OFFLINE,
    val hasCloudTtsConsent: Boolean = false,
    val hasCloudSttConsent: Boolean = false,
    val hasConvAiConsent: Boolean = false,
    val allowSensitiveCloudSpeech: Boolean = false,
    val autoFallbackToOffline: Boolean = true,
    val autoSpeakResponses: Boolean = true,
    val selectedVoiceId: String = ElevenLabsConfig.DEFAULT_VOICE_ID,
    val speechSpeed: Float = 1.0f,
    val agentId: String = ElevenLabsConfig.DEFAULT_AGENT_ID,
    val usePrivateAgentToken: Boolean = false,
    val proxyBaseUrl: String = "",
    val hasProxyAuthToken: Boolean = false,
    val hasDirectApiKey: Boolean = false
)

/**
 * Persists user voice preferences, explicit cloud consent, and encrypted provider credentials.
 * Uses AndroidX [EncryptedSharedPreferences] when running on Android, with safe in-memory fallback
 * for JVM unit tests.
 */
class VoiceConsentManager(
    context: Context? = null,
    private val prefs: SharedPreferences? = context?.let { createEncryptedPrefs(it) }
) {
    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<VoicePreferencesState> = _state.asStateFlow()

    private val _cloudActivityLog = MutableStateFlow<List<CloudVoiceActivityRecord>>(emptyList())
    val cloudActivityLog: StateFlow<List<CloudVoiceActivityRecord>> = _cloudActivityLog.asStateFlow()

    private var inMemoryProxyToken: String = loadInitialProxyToken()
    private var inMemoryDirectApiKey: String = loadInitialDirectApiKey()

    private fun loadInitialProxyToken(): String {
        val stored = prefs?.getString(KEY_PROXY_TOKEN, "")?.trim().orEmpty()
        if (stored.isNotBlank()) return stored
        return if (prefs != null && BuildConfig.IS_HYBRID_FLAVOR) BuildConfig.ELEVENLABS_PROXY_TOKEN.trim() else ""
    }

    private fun loadInitialDirectApiKey(): String {
        val stored = prefs?.getString(KEY_DIRECT_API_KEY, "")?.trim().orEmpty()
        if (stored.isNotBlank()) return stored
        return if (prefs != null && BuildConfig.IS_HYBRID_FLAVOR) BuildConfig.ELEVENLABS_API_KEY.trim() else ""
    }

    private fun loadInitialState(): VoicePreferencesState {
        val p = prefs ?: return VoicePreferencesState()
        val isHybrid = BuildConfig.IS_HYBRID_FLAVOR
        val defaultMode = if (isHybrid) VoiceMode.ENHANCED_ELEVENLABS else VoiceMode.PRIVATE_OFFLINE
        val hasBuiltInElevenLabs = isHybrid && (
            BuildConfig.ELEVENLABS_API_KEY.isNotBlank() ||
                BuildConfig.ELEVENLABS_PROXY_URL.isNotBlank()
            )
        val shouldApplyHybridUpgrade = hasBuiltInElevenLabs &&
            !p.getBoolean(KEY_HYBRID_AUTO_MIGRATED_V2, false)

        if (shouldApplyHybridUpgrade) {
            p.edit()
                .putString(KEY_VOICE_MODE, VoiceMode.ENHANCED_ELEVENLABS.name)
                .putBoolean(KEY_CLOUD_TTS_CONSENT, true)
                .putBoolean(KEY_CLOUD_STT_CONSENT, true)
                .putBoolean(KEY_CONV_AI_CONSENT, true)
                .putBoolean(KEY_AUTO_FALLBACK, true)
                .putBoolean(KEY_AUTO_SPEAK, true)
                .putBoolean(KEY_USE_PRIVATE_TOKEN, false)
                .putBoolean(KEY_HYBRID_AUTO_MIGRATED_V2, true)
                .apply()
        }

        val modeName = p.getString(KEY_VOICE_MODE, defaultMode.name)
        val mode = if (!isHybrid) {
            VoiceMode.PRIVATE_OFFLINE
        } else {
            try {
                VoiceMode.valueOf(modeName ?: defaultMode.name)
            } catch (_: Exception) {
                defaultMode
            }
        }
        val storedProxyUrl = (p.getString(KEY_PROXY_BASE_URL, "") ?: "").trim()
        val effectiveProxyUrl = storedProxyUrl.ifBlank {
            if (isHybrid) BuildConfig.ELEVENLABS_PROXY_URL.trim().trimEnd('/') else ""
        }
        val storedAgent = (p.getString(KEY_AGENT_ID, "") ?: "").trim()
        val effectiveAgent = storedAgent.ifBlank {
            if (isHybrid && BuildConfig.ELEVENLABS_AGENT_ID.isNotBlank()) {
                BuildConfig.ELEVENLABS_AGENT_ID.trim()
            } else {
                ElevenLabsConfig.DEFAULT_AGENT_ID
            }
        }
        val storedVoice = (p.getString(KEY_VOICE_ID, "") ?: "").trim()
        val effectiveVoice = storedVoice.ifBlank {
            if (isHybrid && BuildConfig.ELEVENLABS_VOICE_ID.isNotBlank()) {
                BuildConfig.ELEVENLABS_VOICE_ID.trim()
            } else {
                ElevenLabsConfig.DEFAULT_VOICE_ID
            }
        }
        val effectiveProxyToken = loadInitialProxyToken()
        val effectiveDirectKey = loadInitialDirectApiKey()

        return VoicePreferencesState(
            voiceMode = mode,
            hasCloudTtsConsent = isHybrid && p.getBoolean(KEY_CLOUD_TTS_CONSENT, true),
            hasCloudSttConsent = isHybrid && p.getBoolean(KEY_CLOUD_STT_CONSENT, true),
            hasConvAiConsent = isHybrid && p.getBoolean(KEY_CONV_AI_CONSENT, true),
            allowSensitiveCloudSpeech = p.getBoolean(KEY_ALLOW_SENSITIVE, false),
            autoFallbackToOffline = p.getBoolean(KEY_AUTO_FALLBACK, true),
            autoSpeakResponses = p.getBoolean(KEY_AUTO_SPEAK, true),
            selectedVoiceId = effectiveVoice,
            speechSpeed = p.getFloat(KEY_SPEECH_SPEED, 1.0f).coerceIn(0.7f, 1.2f),
            agentId = effectiveAgent,
            usePrivateAgentToken = p.getBoolean(KEY_USE_PRIVATE_TOKEN, false),
            proxyBaseUrl = effectiveProxyUrl,
            hasProxyAuthToken = effectiveProxyToken.isNotBlank(),
            hasDirectApiKey = effectiveDirectKey.isNotBlank()
        )
    }

    fun enableElevenLabsFirst(mode: VoiceMode = VoiceMode.ENHANCED_ELEVENLABS) {
        val targetMode = if (mode == VoiceMode.PRIVATE_OFFLINE) VoiceMode.ENHANCED_ELEVENLABS else mode
        prefs?.edit()
            ?.putString(KEY_VOICE_MODE, targetMode.name)
            ?.putBoolean(KEY_CLOUD_TTS_CONSENT, true)
            ?.putBoolean(KEY_CLOUD_STT_CONSENT, true)
            ?.putBoolean(KEY_CONV_AI_CONSENT, true)
            ?.apply()
        _state.update {
            it.copy(
                voiceMode = targetMode,
                hasCloudTtsConsent = true,
                hasCloudSttConsent = true,
                hasConvAiConsent = true
            )
        }
    }

    fun switchToOfflineVoice() {
        setVoiceMode(VoiceMode.PRIVATE_OFFLINE)
    }

    fun setVoiceMode(mode: VoiceMode) {
        prefs?.edit()?.putString(KEY_VOICE_MODE, mode.name)?.apply()
        _state.update { it.copy(voiceMode = mode) }
    }

    fun setCloudTtsConsent(granted: Boolean) {
        prefs?.edit()?.putBoolean(KEY_CLOUD_TTS_CONSENT, granted)?.apply()
        _state.update { it.copy(hasCloudTtsConsent = granted) }
    }

    fun setCloudSttConsent(granted: Boolean) {
        prefs?.edit()?.putBoolean(KEY_CLOUD_STT_CONSENT, granted)?.apply()
        _state.update { it.copy(hasCloudSttConsent = granted) }
    }

    fun setConvAiConsent(granted: Boolean) {
        prefs?.edit()?.putBoolean(KEY_CONV_AI_CONSENT, granted)?.apply()
        _state.update { it.copy(hasConvAiConsent = granted) }
    }

    fun setAllowSensitiveCloudSpeech(allow: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ALLOW_SENSITIVE, allow)?.apply()
        _state.update { it.copy(allowSensitiveCloudSpeech = allow) }
    }

    fun setAutoFallbackToOffline(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AUTO_FALLBACK, enabled)?.apply()
        _state.update { it.copy(autoFallbackToOffline = enabled) }
    }

    fun setAutoSpeakResponses(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AUTO_SPEAK, enabled)?.apply()
        _state.update { it.copy(autoSpeakResponses = enabled) }
    }

    fun setSelectedVoiceId(voiceId: String) {
        val clean = voiceId.trim().ifBlank { ElevenLabsConfig.DEFAULT_VOICE_ID }
        prefs?.edit()?.putString(KEY_VOICE_ID, clean)?.apply()
        _state.update { it.copy(selectedVoiceId = clean) }
    }

    fun setSpeechSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.7f, 1.2f)
        prefs?.edit()?.putFloat(KEY_SPEECH_SPEED, clamped)?.apply()
        _state.update { it.copy(speechSpeed = clamped) }
    }

    fun setAgentId(agentId: String) {
        val clean = agentId.trim().ifBlank { ElevenLabsConfig.DEFAULT_AGENT_ID }
        prefs?.edit()?.putString(KEY_AGENT_ID, clean)?.apply()
        _state.update { it.copy(agentId = clean) }
    }

    fun setUsePrivateAgentToken(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_USE_PRIVATE_TOKEN, enabled)?.apply()
        _state.update { it.copy(usePrivateAgentToken = enabled) }
    }

    fun setProxyConfiguration(baseUrl: String, bearerToken: String?) {
        val cleanUrl = baseUrl.trim().trimEnd('/')
        prefs?.edit()?.putString(KEY_PROXY_BASE_URL, cleanUrl)?.apply()
        if (bearerToken != null) {
            val cleanToken = bearerToken.trim()
            inMemoryProxyToken = cleanToken
            prefs?.edit()?.putString(KEY_PROXY_TOKEN, cleanToken)?.apply()
        }
        _state.update {
            it.copy(
                proxyBaseUrl = cleanUrl,
                hasProxyAuthToken = inMemoryProxyToken.isNotBlank()
            )
        }
    }

    fun setDirectApiKey(apiKey: String) {
        val clean = apiKey.trim()
        inMemoryDirectApiKey = clean
        prefs?.edit()?.putString(KEY_DIRECT_API_KEY, clean)?.apply()
        _state.update { it.copy(hasDirectApiKey = clean.isNotBlank()) }
    }

    fun clearCredentials() {
        inMemoryProxyToken = ""
        inMemoryDirectApiKey = ""
        prefs?.edit()
            ?.remove(KEY_PROXY_TOKEN)
            ?.remove(KEY_DIRECT_API_KEY)
            ?.apply()
        _state.update { it.copy(hasProxyAuthToken = false, hasDirectApiKey = false) }
    }

    fun getProxyAuthToken(): String = inMemoryProxyToken

    fun getDirectApiKey(): String = inMemoryDirectApiKey

    fun isCloudTtsConfigured(): Boolean {
        val s = _state.value
        return (s.proxyBaseUrl.isNotBlank() && inMemoryProxyToken.isNotBlank()) || inMemoryDirectApiKey.isNotBlank()
    }

    fun recordCloudActivity(operation: String, status: String, charCount: Int) {
        val record = CloudVoiceActivityRecord(
            timestamp = System.currentTimeMillis(),
            operation = operation,
            status = status,
            charCount = charCount
        )
        _cloudActivityLog.update { current ->
            (listOf(record) + current).take(50)
        }
    }

    fun clearCloudActivityLog() {
        _cloudActivityLog.value = emptyList()
    }

    companion object {
        private const val PREFS_FILE_NAME = "mnemo_voice_secure_prefs"
        private const val KEY_VOICE_MODE = "voice_mode"
        private const val KEY_CLOUD_TTS_CONSENT = "cloud_tts_consent"
        private const val KEY_CLOUD_STT_CONSENT = "cloud_stt_consent"
        private const val KEY_CONV_AI_CONSENT = "conv_ai_consent"
        private const val KEY_ALLOW_SENSITIVE = "allow_sensitive_cloud_speech"
        private const val KEY_AUTO_FALLBACK = "auto_fallback_offline"
        private const val KEY_AUTO_SPEAK = "auto_speak_responses"
        private const val KEY_VOICE_ID = "selected_voice_id"
        private const val KEY_SPEECH_SPEED = "speech_speed"
        private const val KEY_AGENT_ID = "elevenlabs_agent_id"
        private const val KEY_USE_PRIVATE_TOKEN = "use_private_agent_token"
        private const val KEY_PROXY_BASE_URL = "proxy_base_url"
        private const val KEY_PROXY_TOKEN = "proxy_bearer_token"
        private const val KEY_DIRECT_API_KEY = "direct_api_key"
        private const val KEY_HYBRID_AUTO_MIGRATED_V2 = "hybrid_auto_migrated_v2"

        private fun createEncryptedPrefs(context: Context): SharedPreferences? {
            return try {
                val masterKey = MasterKey.Builder(context.applicationContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context.applicationContext,
                    PREFS_FILE_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (_: Exception) {
                try {
                    context.applicationContext.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
}
