package com.mnemo.app.feature.voice.provider

import kotlinx.coroutines.flow.StateFlow

/**
 * Abstraction for observing network connectivity without coupling domain logic to Android ConnectivityManager.
 */
interface NetworkAvailabilityMonitor {
    fun isNetworkAvailable(): Boolean
    fun observeNetworkAvailable(): StateFlow<Boolean>
    fun release() {}
}
