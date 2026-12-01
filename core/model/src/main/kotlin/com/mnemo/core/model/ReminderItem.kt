package com.mnemo.core.model

enum class ReminderStatus {
    PROPOSED,
    PENDING,
    COMPLETED,
    DISMISSED
}

/**
 * Represents a smart reminder or extracted commitment stored locally in encrypted storage.
 */
data class ReminderItem(
    val id: String,
    val title: String,
    val notes: String = "",
    val dueAt: Long? = null,
    val status: ReminderStatus = ReminderStatus.PENDING,
    val sourceMemoryId: String? = null,
    val sourceUri: String = "",
    val personName: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    init {
        require(id.isNotBlank()) { "ReminderItem id must not be blank" }
        require(title.isNotBlank()) { "ReminderItem title must not be blank" }
    }
}
