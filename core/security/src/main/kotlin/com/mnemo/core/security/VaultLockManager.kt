package com.mnemo.core.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class VaultLockState(
    val isLocked: Boolean = true,
    val autoLockTimeoutMs: Long = DEFAULT_AUTO_LOCK_TIMEOUT_MS,
    val lastUnlockedAtMs: Long = 0L,
    val lastActivityAtMs: Long = 0L
) {
    companion object {
        const val TIMEOUT_IMMEDIATE_MS = 0L
        const val TIMEOUT_1_MIN_MS = 60_000L
        const val TIMEOUT_5_MIN_MS = 300_000L
        const val TIMEOUT_15_MIN_MS = 900_000L
        const val DEFAULT_AUTO_LOCK_TIMEOUT_MS = TIMEOUT_5_MIN_MS
    }
}

/**
 * Coordinates Private Memory Vault lock state and inactivity auto-lock enforcement.
 */
class VaultLockManager(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    initialLocked: Boolean = true,
    initialTimeoutMs: Long = VaultLockState.DEFAULT_AUTO_LOCK_TIMEOUT_MS
) {
    private val _state = MutableStateFlow(
        VaultLockState(
            isLocked = initialLocked,
            autoLockTimeoutMs = initialTimeoutMs
        )
    )
    val state: StateFlow<VaultLockState> = _state.asStateFlow()

    fun unlock() {
        val now = clockMs()
        _state.update {
            it.copy(
                isLocked = false,
                lastUnlockedAtMs = now,
                lastActivityAtMs = now
            )
        }
    }

    fun lock() {
        _state.update { it.copy(isLocked = true) }
    }

    fun setAutoLockTimeout(timeoutMs: Long) {
        _state.update { it.copy(autoLockTimeoutMs = timeoutMs.coerceAtLeast(0L)) }
    }

    fun recordUserActivity() {
        val current = _state.value
        if (!current.isLocked) {
            _state.update { it.copy(lastActivityAtMs = clockMs()) }
        }
    }

    fun onAppBackgrounded() {
        if (_state.value.autoLockTimeoutMs == VaultLockState.TIMEOUT_IMMEDIATE_MS) {
            lock()
        } else {
            evaluateAutoLock()
        }
    }

    /**
     * Checks inactivity elapsed since [VaultLockState.lastActivityAtMs] and locks if expired.
     * @return True if the vault is currently locked after evaluation.
     */
    fun evaluateAutoLock(): Boolean {
        val current = _state.value
        if (current.isLocked) return true
        val timeout = current.autoLockTimeoutMs
        if (timeout == VaultLockState.TIMEOUT_IMMEDIATE_MS) {
            return false
        }
        val elapsed = clockMs() - current.lastActivityAtMs
        if (elapsed >= timeout) {
            lock()
            return true
        }
        return false
    }
}
