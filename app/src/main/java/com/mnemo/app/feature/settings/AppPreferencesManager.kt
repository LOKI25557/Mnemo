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
    val dataRetentionDays: Int = 30,
    val preferDarkTheme: Boolean = true,
    val followSystemTheme: Boolean = false
)

/**
 * Encrypted storage for app-level onboarding, biometric lock, retention policy, and theme mode.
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
            dataRetentionDays = p.getInt(KEY_RETENTION_DAYS, 30),
            preferDarkTheme = p.getBoolean(KEY_PREFER_DARK, true),
            followSystemTheme = p.getBoolean(KEY_FOLLOW_SYSTEM_THEME, false)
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
        prefs?.edit()?.putInt(KEY_RETENTION_DAYS, days)?.apply()
        _state.update { it.copy(dataRetentionDays = days) }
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
        private const val KEY_PREFER_DARK = "prefer_dark_theme"
        private const val KEY_FOLLOW_SYSTEM_THEME = "follow_system_theme"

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
