package com.mnemo.app.feature.activity

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mnemo.app.background.reminders.ReminderScheduler
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import com.mnemo.core.model.repository.ReminderRepository
import com.mnemo.intelligence.reminders.DailyBrief
import com.mnemo.intelligence.reminders.DailyBriefGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ActivityUiState(
    val brief: DailyBrief? = null,
    val proposedCommitments: List<ReminderItem> = emptyList(),
    val activeReminders: List<ReminderItem> = emptyList(),
    val completedReminders: List<ReminderItem> = emptyList(),
    val todayEvents: List<MemoryItem> = emptyList(),
    val recentNotifications: List<MemoryItem> = emptyList(),
    val isRefreshing: Boolean = false,
    val statusBanner: String? = null
)

class ActivityViewModel(
    private val reminderRepository: ReminderRepository,
    private val reminderScheduler: ReminderScheduler,
    private val dailyBriefGenerator: DailyBriefGenerator
) : ViewModel() {

    private val _uiState = MutableStateFlow(ActivityUiState())
    val uiState: StateFlow<ActivityUiState> = _uiState.asStateFlow()

    init {
        observeReminders()
        refreshBrief()
    }

    fun refreshBrief() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            try {
                val brief = withContext(Dispatchers.IO) { dailyBriefGenerator.generateBrief() }
                _uiState.update {
                    it.copy(
                        brief = brief,
                        todayEvents = brief.todayEvents,
                        recentNotifications = brief.recentNotifications,
                        isRefreshing = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isRefreshing = false, statusBanner = "Could not refresh brief: ${e.message}")
                }
            }
        }
    }

    fun createReminder(title: String, notes: String, dueInHours: Long?) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val dueAt = dueInHours?.let { System.currentTimeMillis() + it * 3_600_000L }
            withContext(Dispatchers.IO) {
                reminderScheduler.createReminder(title = title, notes = notes, dueAtMs = dueAt)
            }
            _uiState.update { it.copy(statusBanner = "Reminder scheduled locally") }
        }
    }

    fun approveCommitment(item: ReminderItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reminderScheduler.approveCommitment(item) }
            _uiState.update { it.copy(statusBanner = "Commitment approved as active reminder") }
        }
    }

    fun dismissCommitment(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reminderScheduler.dismissReminder(id) }
        }
    }

    fun completeReminder(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reminderScheduler.completeReminder(id) }
        }
    }

    fun snoozeReminder(item: ReminderItem) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reminderScheduler.snoozeReminder(item, delayMinutes = 30) }
            _uiState.update { it.copy(statusBanner = "Snoozed for 30 minutes") }
        }
    }

    fun deleteReminder(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { reminderRepository.deleteById(id) }
        }
    }

    fun clearBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    private fun observeReminders() {
        viewModelScope.launch {
            try {
                reminderRepository.observeAll().collect { all ->
                    _uiState.update {
                        it.copy(
                            proposedCommitments = all.filter { r -> r.status == ReminderStatus.PROPOSED },
                            activeReminders = all.filter { r -> r.status == ReminderStatus.PENDING },
                            completedReminders = all.filter { r -> r.status == ReminderStatus.COMPLETED }.take(5)
                        )
                    }
                }
            } catch (_: Exception) {}
        }
    }
}
