package com.mnemo.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.BuildConfig
import com.mnemo.app.background.reminders.ReminderScheduler
import com.mnemo.app.feature.bubble.BubbleOverlayController
import com.mnemo.app.feature.bubble.OverlayPermissionManager
import com.mnemo.app.feature.voice.provider.VoiceConsentManager
import com.mnemo.connectors.framework.ConnectorManager
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import com.mnemo.core.model.connector.CalendarConnector
import com.mnemo.core.model.repository.MemoryRepository
import com.mnemo.core.model.repository.ReminderRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

class HomeViewModel(
    private val memoryRepository: MemoryRepository,
    private val overlayController: BubbleOverlayController? = null,
    private val permissionManager: OverlayPermissionManager? = null,
    private val reminderRepository: ReminderRepository? = null,
    private val calendarConnector: CalendarConnector? = null,
    private val connectorManager: ConnectorManager? = null,
    private val reminderScheduler: ReminderScheduler? = null,
    private val voiceConsentManager: VoiceConsentManager? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(isHybridFlavor = BuildConfig.IS_HYBRID_FLAVOR)
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        observeMemoryCount()
        observeReminders()
        observeVoicePreferences()
        loadRecentMemories()
        refreshDashboardData()
        refreshOverlayStatus()
        observeOverlayVisibility()
    }

    fun selectFilter(filter: DataSourceType?) {
        _uiState.update { it.copy(selectedFilter = filter) }
        loadRecentMemories()
    }

    fun refreshDashboardData() {
        viewModelScope.launch {
            try {
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val start = cal.timeInMillis
                val end = start + 24L * 60 * 60 * 1000 - 1
                val events = if (calendarConnector?.hasPermission() == true) {
                    calendarConnector.getEvents(start, end)
                } else {
                    emptyList()
                }
                val connectors = connectorManager?.refreshStatuses().orEmpty()
                _uiState.update {
                    it.copy(
                        todayEvents = events,
                        connectorStatuses = connectors
                    )
                }
            } catch (_: Exception) {}
        }
    }

    fun toggleReminderCompleted(reminder: ReminderItem) {
        viewModelScope.launch {
            try {
                val nextStatus = when (reminder.status) {
                    ReminderStatus.COMPLETED -> ReminderStatus.PENDING
                    ReminderStatus.PROPOSED -> {
                        reminderScheduler?.approveCommitment(reminder)
                        return@launch
                    }
                    else -> ReminderStatus.COMPLETED
                }
                reminderRepository?.updateStatus(reminder.id, nextStatus)
            } catch (_: Exception) {}
        }
    }

    fun refreshOverlayStatus() {
        val hasPerm = permissionManager?.hasOverlayPermission() ?: false
        val isActive = overlayController?.isOverlayVisible() ?: false
        _uiState.update {
            it.copy(
                hasOverlayPermission = hasPerm,
                isFloatingBubbleActive = isActive
            )
        }
    }

    fun toggleFloatingBubble(enable: Boolean): Boolean {
        refreshOverlayStatus()
        if (enable) {
            val hasPerm = permissionManager?.hasOverlayPermission() ?: false
            if (!hasPerm) {
                return false
            }
            val shown = overlayController?.showOverlay() ?: false
            _uiState.update { it.copy(isFloatingBubbleActive = shown) }
            return shown
        } else {
            overlayController?.hideOverlay()
            _uiState.update { it.copy(isFloatingBubbleActive = false) }
            return true
        }
    }

    fun loadRecentMemories() {
        viewModelScope.launch {
            try {
                val filter = _uiState.value.selectedFilter
                val recent = if (filter != null) {
                    memoryRepository.getBySource(filter, limit = 6)
                } else {
                    memoryRepository.search("", limit = 6)
                }
                _uiState.update { it.copy(recentMemories = recent) }
            } catch (_: Exception) {}
        }
    }

    fun deleteMemory(id: String) {
        viewModelScope.launch {
            try {
                memoryRepository.deleteById(id)
                loadRecentMemories()
            } catch (_: Exception) {}
        }
    }

    private fun observeMemoryCount() {
        viewModelScope.launch {
            try {
                memoryRepository.observeCount().collect { count ->
                    _uiState.update { it.copy(totalMemoriesCount = count) }
                    loadRecentMemories()
                }
            } catch (_: Exception) {}
        }
    }

    private fun observeReminders() {
        val repo = reminderRepository ?: return
        viewModelScope.launch {
            try {
                repo.observeAll().collect { all ->
                    val active = all.filter { it.status == ReminderStatus.PENDING || it.status == ReminderStatus.PROPOSED }
                    val proposedCount = all.count { it.status == ReminderStatus.PROPOSED }
                    _uiState.update {
                        it.copy(
                            reminders = active.take(6),
                            proposedCommitmentsCount = proposedCount
                        )
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun observeVoicePreferences() {
        val manager = voiceConsentManager ?: return
        viewModelScope.launch {
            manager.state.collect { prefs ->
                _uiState.update { it.copy(voiceMode = prefs.voiceMode) }
            }
        }
    }

    private fun observeOverlayVisibility() {
        val controller = overlayController ?: return
        viewModelScope.launch {
            controller.observeOverlayVisible().collect { isActive ->
                _uiState.update { it.copy(isFloatingBubbleActive = isActive) }
            }
        }
    }
}
