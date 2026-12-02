package com.mnemo.app.feature.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AppPreferencesState(
    val hasCompletedOnboarding: Boolean = false,
    val isProfileLoggedIn: Boolean = false,
    val userPhoneNumber: String = "",
    val userEmail: String = "",
    val userNickname: String = "",
    val isManualOfflineOverride: Boolean = false,
    val isBiometricLockEnabled: Boolean = false,
    val dataRetentionDays: Int = 7,
    val futureCloudSyncIntervalHours: Int = 24,
    val vaultAutoLockTimeoutMs: Long = 300_000L,
    val preferDarkTheme: Boolean = false,
    val followSystemTheme: Boolean = false,
    val excludedNotificationPackages: Set<String> = emptySet(),
    val flagSecureEnabled: Boolean = true,
    val isCloudArchivingEnabled: Boolean = false,
    val cloudWifiOnly: Boolean = true,
    val isCloudObservabilityEnabled: Boolean = false,
    val isStorageOptimizationPruneEnabled: Boolean = false,
    val lastTrustedClockMs: Long = 0L,
    val cloudQuotaBytes: Long = 25L * 1024L * 1024L,
    val cloudWorkerUrl: String = "",
    val cloudWebClientId: String = "",
    val lastCloudSyncAtMs: Long = 0L,
    val lastCloudSyncMessage: String = ""
)

/**
 * Encrypted storage for app-level onboarding, biometric lock, retention policy, auto-lock,
 * future cloud sync cadence (disabled in local-only phase), excluded apps, and theme mode.
 */
class AppPreferencesManager(
    context: Context? = null,
    private val prefs: SharedPreferences? = context?.let { createPrefs(it) }
) {
    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<AppPreferencesState> = _state.asStateFlow()

    private fun loadInitial(): AppPreferencesState {
        val p = prefs ?: return AppPreferencesState()
        return AppPreferencesState(
            hasCompletedOnboarding = p.getBoolean(KEY_ONBOARDED, false),
            isProfileLoggedIn = p.getBoolean(KEY_PROFILE_LOGGED_IN, false),
            userPhoneNumber = p.getString(KEY_USER_PHONE, "") ?: "",
            userEmail = p.getString(KEY_USER_EMAIL, "") ?: "",
            userNickname = p.getString(KEY_USER_NICKNAME, "") ?: "",
            isManualOfflineOverride = p.getBoolean(KEY_MANUAL_OFFLINE_OVERRIDE, false),
            isBiometricLockEnabled = p.getBoolean(KEY_BIOMETRIC_LOCK, false),
            dataRetentionDays = sanitizeRetentionDays(p.getInt(KEY_RETENTION_DAYS, 7)),
            futureCloudSyncIntervalHours = p.getInt(KEY_SYNC_INTERVAL_HOURS, 24),
            vaultAutoLockTimeoutMs = p.getLong(KEY_VAULT_LOCK_TIMEOUT_MS, 300_000L),
            preferDarkTheme = p.getBoolean(KEY_PREFER_DARK, false),
            followSystemTheme = p.getBoolean(KEY_FOLLOW_SYSTEM_THEME, false),
            excludedNotificationPackages = p.getStringSet(KEY_EXCLUDED_PACKAGES, emptySet())?.toSet() ?: emptySet(),
            flagSecureEnabled = p.getBoolean(KEY_FLAG_SECURE, true),
            isCloudArchivingEnabled = p.getBoolean(KEY_CLOUD_ARCHIVING_ENABLED, false),
            cloudWifiOnly = p.getBoolean(KEY_CLOUD_WIFI_ONLY, true),
            isCloudObservabilityEnabled = p.getBoolean(KEY_CLOUD_OBSERVABILITY_ENABLED, false),
            isStorageOptimizationPruneEnabled = p.getBoolean(KEY_STORAGE_OPTIMIZATION_PRUNE, false),
            lastTrustedClockMs = p.getLong(KEY_LAST_TRUSTED_CLOCK_MS, 0L),
            cloudQuotaBytes = p.getLong(KEY_CLOUD_QUOTA_BYTES, 25L * 1024L * 1024L),
            cloudWorkerUrl = p.getString(KEY_CLOUD_WORKER_URL, "") ?: "",
            cloudWebClientId = p.getString(KEY_CLOUD_WEB_CLIENT_ID, "") ?: "",
            lastCloudSyncAtMs = p.getLong(KEY_LAST_CLOUD_SYNC_AT, 0L),
            lastCloudSyncMessage = p.getString(KEY_LAST_CLOUD_SYNC_MSG, "") ?: ""
        )
    }

    fun setOnboardingCompleted(completed: Boolean = true) {
        prefs?.edit()?.putBoolean(KEY_ONBOARDED, completed)?.apply()
        _state.update { it.copy(hasCompletedOnboarding = completed) }
    }

    fun saveUserProfile(phoneNumber: String, email: String, nickname: String) {
        val cleanPhone = phoneNumber.trim()
        val cleanEmail = email.trim()
        val cleanNick = nickname.trim().ifBlank { "Friend" }
        prefs?.edit()
            ?.putString(KEY_USER_PHONE, cleanPhone)
            ?.putString(KEY_USER_EMAIL, cleanEmail)
            ?.putString(KEY_USER_NICKNAME, cleanNick)
            ?.putBoolean(KEY_PROFILE_LOGGED_IN, true)
            ?.putBoolean(KEY_ONBOARDED, true)
            ?.apply()
        _state.update {
            it.copy(
                userPhoneNumber = cleanPhone,
                userEmail = cleanEmail,
                userNickname = cleanNick,
                isProfileLoggedIn = true,
                hasCompletedOnboarding = true
            )
        }
    }

    fun setManualOfflineOverride(offline: Boolean) {
        prefs?.edit()?.putBoolean(KEY_MANUAL_OFFLINE_OVERRIDE, offline)?.apply()
        _state.update { it.copy(isManualOfflineOverride = offline) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_BIOMETRIC_LOCK, enabled)?.apply()
        _state.update { it.copy(isBiometricLockEnabled = enabled) }
    }

    fun setDataRetentionDays(days: Int) {
        val sanitized = sanitizeRetentionDays(days)
        prefs?.edit()?.putInt(KEY_RETENTION_DAYS, sanitized)?.apply()
        _state.update { it.copy(dataRetentionDays = sanitized) }
    }

    fun setCloudObservabilityEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_CLOUD_OBSERVABILITY_ENABLED, enabled)?.apply()
        _state.update { it.copy(isCloudObservabilityEnabled = enabled) }
    }

    fun setStorageOptimizationPruneEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_STORAGE_OPTIMIZATION_PRUNE, enabled)?.apply()
        _state.update { it.copy(isStorageOptimizationPruneEnabled = enabled) }
    }

    fun advanceTrustedClock(observedNowMs: Long) {
        val current = _state.value.lastTrustedClockMs
        if (observedNowMs > current) {
            prefs?.edit()?.putLong(KEY_LAST_TRUSTED_CLOCK_MS, observedNowMs)?.apply()
            _state.update { it.copy(lastTrustedClockMs = observedNowMs) }
        }
    }

    private fun sanitizeRetentionDays(days: Int): Int {
        if (days == -1) return -1 // Never archive
        return when {
            days >= 90 -> 90
            days >= 30 -> 30
            days >= 14 -> 14
            else -> 7 // Minimum 7 full days enforced; zero-day or <7 days never allowed
        }
    }

    fun setFutureCloudSyncIntervalHours(hours: Int) {
        val sanitized = if (hours in listOf(1, 6, 12, 24)) hours else 24
        prefs?.edit()?.putInt(KEY_SYNC_INTERVAL_HOURS, sanitized)?.apply()
        _state.update { it.copy(futureCloudSyncIntervalHours = sanitized) }
    }

    fun setCloudArchivingEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_CLOUD_ARCHIVING_ENABLED, enabled)?.apply()
        _state.update { it.copy(isCloudArchivingEnabled = enabled) }
    }

    fun setCloudWifiOnly(wifiOnly: Boolean) {
        prefs?.edit()?.putBoolean(KEY_CLOUD_WIFI_ONLY, wifiOnly)?.apply()
        _state.update { it.copy(cloudWifiOnly = wifiOnly) }
    }

    fun setCloudWorkerUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        prefs?.edit()?.putString(KEY_CLOUD_WORKER_URL, clean)?.apply()
        _state.update { it.copy(cloudWorkerUrl = clean) }
    }

    fun setCloudWebClientId(clientId: String) {
        val clean = clientId.trim()
        prefs?.edit()?.putString(KEY_CLOUD_WEB_CLIENT_ID, clean)?.apply()
        _state.update { it.copy(cloudWebClientId = clean) }
    }

    fun setCloudQuotaBytes(bytes: Long) {
        val sanitized = bytes.coerceAtLeast(1024L * 1024L)
        prefs?.edit()?.putLong(KEY_CLOUD_QUOTA_BYTES, sanitized)?.apply()
        _state.update { it.copy(cloudQuotaBytes = sanitized) }
    }

    fun recordCloudSyncResult(timestampMs: Long, message: String) {
        prefs?.edit()
            ?.putLong(KEY_LAST_CLOUD_SYNC_AT, timestampMs)
            ?.putString(KEY_LAST_CLOUD_SYNC_MSG, message)
            ?.apply()
        _state.update {
            it.copy(lastCloudSyncAtMs = timestampMs, lastCloudSyncMessage = message)
        }
    }

    fun setVaultAutoLockTimeoutMs(timeoutMs: Long) {
        val sanitized = timeoutMs.coerceAtLeast(0L)
        prefs?.edit()?.putLong(KEY_VAULT_LOCK_TIMEOUT_MS, sanitized)?.apply()
        _state.update { it.copy(vaultAutoLockTimeoutMs = sanitized) }
    }

    fun setExcludedNotificationPackages(packages: Set<String>) {
        prefs?.edit()?.putStringSet(KEY_EXCLUDED_PACKAGES, packages)?.apply()
        _state.update { it.copy(excludedNotificationPackages = packages) }
    }

    fun toggleExcludedNotificationPackage(packageName: String, excluded: Boolean) {
        val updated = _state.value.excludedNotificationPackages.toMutableSet().apply {
            if (excluded) add(packageName) else remove(packageName)
        }
        setExcludedNotificationPackages(updated)
    }

    fun setFlagSecureEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_FLAG_SECURE, enabled)?.apply()
        _state.update { it.copy(flagSecureEnabled = enabled) }
    }

    fun setThemePreference(preferDark: Boolean, followSystem: Boolean) {
        prefs?.edit()
            ?.putBoolean(KEY_PREFER_DARK, preferDark)
            ?.putBoolean(KEY_FOLLOW_SYSTEM_THEME, followSystem)
            ?.apply()
        _state.update { it.copy(preferDarkTheme = preferDark, followSystemTheme = followSystem) }
    }

    fun resetPreferencesOnWipe() {
        prefs?.edit()?.clear()?.apply()
        _state.value = AppPreferencesState(hasCompletedOnboarding = true)
    }

    companion object {
        private const val FILE_NAME = "mnemo_app_prefs"
        private const val KEY_ONBOARDED = "onboarding_completed"
        private const val KEY_PROFILE_LOGGED_IN = "profile_logged_in"
        private const val KEY_USER_PHONE = "user_phone_number"
        private const val KEY_USER_EMAIL = "user_email"
        private const val KEY_USER_NICKNAME = "user_nickname"
        private const val KEY_MANUAL_OFFLINE_OVERRIDE = "manual_offline_override"
        private const val KEY_BIOMETRIC_LOCK = "biometric_lock_enabled"
        private const val KEY_RETENTION_DAYS = "data_retention_days"
        private const val KEY_SYNC_INTERVAL_HOURS = "future_sync_interval_hours"
        private const val KEY_VAULT_LOCK_TIMEOUT_MS = "vault_auto_lock_timeout_ms"
        private const val KEY_PREFER_DARK = "prefer_dark_theme"
        private const val KEY_FOLLOW_SYSTEM_THEME = "follow_system_theme"
        private const val KEY_EXCLUDED_PACKAGES = "excluded_notification_packages"
        private const val KEY_FLAG_SECURE = "flag_secure_enabled"
        private const val KEY_CLOUD_ARCHIVING_ENABLED = "cloud_archiving_enabled"
        private const val KEY_CLOUD_WIFI_ONLY = "cloud_wifi_only"
        private const val KEY_CLOUD_OBSERVABILITY_ENABLED = "cloud_observability_enabled"
        private const val KEY_STORAGE_OPTIMIZATION_PRUNE = "storage_optimization_prune_enabled"
        private const val KEY_LAST_TRUSTED_CLOCK_MS = "last_trusted_clock_ms"
        private const val KEY_CLOUD_QUOTA_BYTES = "cloud_quota_bytes"
        private const val KEY_CLOUD_WORKER_URL = "cloud_worker_url"
        private const val KEY_CLOUD_WEB_CLIENT_ID = "cloud_web_client_id"
        private const val KEY_LAST_CLOUD_SYNC_AT = "last_cloud_sync_at"
        private const val KEY_LAST_CLOUD_SYNC_MSG = "last_cloud_sync_msg"

        private fun createPrefs(context: Context): SharedPreferences? {
            return try {
                val masterKey = MasterKey.Builder(context.applicationContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context.applicationContext,
                    FILE_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (_: Exception) {
                try {
                    context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }
}
