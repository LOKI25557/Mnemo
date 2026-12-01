package com.mnemo.core.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.mnemo.core.model.security.BiometricAuthManager
import kotlinx.coroutines.suspendCancellableCoroutine
import java.lang.ref.WeakReference
import kotlin.coroutines.resume

/**
 * Biometric authentication adapter wrapping AndroidX [BiometricManager] and [BiometricPrompt].
 */
class MnemoBiometricManager(
    private val context: Context
) : BiometricAuthManager {

    private val biometricManager = BiometricManager.from(context)

    @Volatile
    private var currentActivityRef: WeakReference<FragmentActivity>? = null

    fun attachActivity(activity: FragmentActivity) {
        currentActivityRef = WeakReference(activity)
    }

    override fun canAuthenticate(): Boolean {
        val result = biometricManager.canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
        return result == BiometricManager.BIOMETRIC_SUCCESS
    }

    override fun getAvailabilityStatus(): String {
        return when (biometricManager.canAuthenticate(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)) {
            BiometricManager.BIOMETRIC_SUCCESS -> "Hardware biometric / device credential ready"
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "No biometric hardware available"
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "Biometric hardware currently unavailable"
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "No biometrics enrolled on device"
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> "Security update required"
            else -> "Unsupported or locked"
        }
    }

    override suspend fun authenticate(title: String, subtitle: String): Boolean {
        val activity = currentActivityRef?.get() ?: return false
        return authenticateWithActivity(activity, title, subtitle)
    }

    suspend fun authenticateWithActivity(
        activity: FragmentActivity,
        title: String,
        subtitle: String
    ): Boolean {
        if (!canAuthenticate() || activity.isFinishing || activity.isDestroyed) {
            return false
        }

        return suspendCancellableCoroutine { continuation ->
            val executor = ContextCompat.getMainExecutor(activity)
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
                .build()

            val prompt = BiometricPrompt(
                activity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        if (continuation.isActive) continuation.resume(false)
                    }

                    override fun onAuthenticationFailed() {
                        // BiometricPrompt keeps allowing retries until success or cancel/error
                    }
                }
            )

            executor.execute {
                try {
                    prompt.authenticate(promptInfo)
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resume(false)
                }
            }

            continuation.invokeOnCancellation {
                try {
                    prompt.cancelAuthentication()
                } catch (_: Exception) {}
            }
        }
    }
}
