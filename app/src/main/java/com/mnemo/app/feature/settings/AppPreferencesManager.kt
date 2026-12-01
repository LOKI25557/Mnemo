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
    val isBiometricLockEnabled: Boolean = false,
    val dataRetentionDays: Int = 7,
    val futureCloudSyncIntervalHours: Int = 24,
    val vaultAutoLockTimeoutMs: Long = 300_000L,
    val preferDarkTheme: Boolean = false,
    val followSystemTheme: Boolean = false,
    val excludedNotificationPackages: Set<String> = emptySet(),
    val flagSecureEnabled: Boolean = true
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
            isBiometricLockEnabled = p.getBoolean(KEY_BIOMETRIC_LOCK, false),
            dataRetentionDays = p.getInt(KEY_RETENTION_DAYS, 7),
            futureCloudSyncIntervalHours = p.getInt(KEY_SYNC_INTERVAL_HOURS, 24),
            vaultAutoLockTimeoutMs = p.getLong(KEY_VAULT_LOCK_TIMEOUT_MS, 300_000L),
            preferDarkTheme = p.getBoolean(KEY_PREFER_DARK, false),
            followSystemTheme = p.getBoolean(KEY_FOLLOW_SYSTEM_THEME, false),
            excludedNotificationPackages = p.getStringSet(KEY_EXCLUDED_PACKAGES, emptySet())?.toSet() ?: emptySet(),
            flagSecureEnabled = p.getBoolean(KEY_FLAG_SECURE, true)
        )
    }

    fun setOnboardingCompleted(completed: Boolean = true) {
        prefs?.edit()?.putBoolean(KEY_ONBOARDED, completed)?.apply()
        _state.update { it.copy(hasCompletedOnboarding = completed) }
    }

    fun setBiometricLockEnabled(enabled: Boolean) {
        prefs?.edit()?.putBoolean(KEY_BIOMETRIC_LOCK, enabled)?.apply()
        _state.update { it.copy(isBiometricLockEnabled = enabled) }
    }

    fun setDataRetentionDays(days: Int) {
        val sanitized = days.coerceIn(3, 30)
        prefs?.edit()?.putInt(KEY_RETENTION_DAYS, sanitized)?.apply()
        _state.update { it.copy(dataRetentionDays = sanitized) }
    }

    fun setFutureCloudSyncIntervalHours(hours: Int) {
        val sanitized = if (hours in listOf(6, 12, 24, 48)) hours else 24
        prefs?.edit()?.putInt(KEY_SYNC_INTERVAL_HOURS, sanitized)?.apply()
        _state.update { it.copy(futureCloudSyncIntervalHours = sanitized) }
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
        private const val KEY_BIOMETRIC_LOCK = "biometric_lock_enabled"
        private const val KEY_RETENTION_DAYS = "data_retention_days"
        private const val KEY_SYNC_INTERVAL_HOURS = "future_sync_interval_hours"
        private const val KEY_VAULT_LOCK_TIMEOUT_MS = "vault_auto_lock_timeout_ms"
        private const val KEY_PREFER_DARK = "prefer_dark_theme"
        private const val KEY_FOLLOW_SYSTEM_THEME = "follow_system_theme"
        private const val KEY_EXCLUDED_PACKAGES = "excluded_notification_packages"
        private const val KEY_FLAG_SECURE = "flag_secure_enabled"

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
