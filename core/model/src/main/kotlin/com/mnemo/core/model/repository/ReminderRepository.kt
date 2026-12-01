package com.mnemo.core.model.repository

import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import kotlinx.coroutines.flow.Flow

interface ReminderRepository {
    suspend fun insert(item: ReminderItem)
    suspend fun insertAll(items: List<ReminderItem>)
    suspend fun updateStatus(id: String, status: ReminderStatus): Boolean
    suspend fun update(item: ReminderItem): Boolean
    suspend fun deleteById(id: String): Boolean
    suspend fun getAll(): List<ReminderItem>
    suspend fun getByStatus(status: ReminderStatus): List<ReminderItem>
    fun observeAll(): Flow<List<ReminderItem>>
    suspend fun deleteAll()
}
