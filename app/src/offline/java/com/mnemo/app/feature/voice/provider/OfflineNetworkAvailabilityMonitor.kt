package com.mnemo.app.feature.voice.provider

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Offline flavor network monitor: always reports offline so cloud paths are never invoked.
 */
class OfflineNetworkAvailabilityMonitor : NetworkAvailabilityMonitor {
    private val _networkAvailable = MutableStateFlow(false)

    override fun isNetworkAvailable(): Boolean = false

    override fun observeNetworkAvailable(): StateFlow<Boolean> = _networkAvailable.asStateFlow()
}
