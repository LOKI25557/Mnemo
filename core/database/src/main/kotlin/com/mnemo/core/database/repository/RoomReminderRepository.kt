package com.mnemo.core.database.repository

import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.dao.ReminderDao
import com.mnemo.core.database.entity.ReminderEntity
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import com.mnemo.core.model.repository.ReminderRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomReminderRepository(
    private val reminderDao: ReminderDao
) : ReminderRepository {

    override suspend fun insert(item: ReminderItem) {
        MnemoDatabase.withOperation {
            reminderDao.insert(ReminderEntity.fromDomainModel(item))
        }
    }

    override suspend fun insertAll(items: List<ReminderItem>) {
        MnemoDatabase.withOperation {
            reminderDao.insertAll(items.map { ReminderEntity.fromDomainModel(it) })
        }
    }

    override suspend fun updateStatus(id: String, status: ReminderStatus): Boolean {
        return MnemoDatabase.withOperation {
            reminderDao.updateStatus(id, status.name, System.currentTimeMillis()) > 0
        }
    }

    override suspend fun update(item: ReminderItem): Boolean {
        return MnemoDatabase.withOperation {
            reminderDao.insert(ReminderEntity.fromDomainModel(item.copy(updatedAt = System.currentTimeMillis())))
            true
        }
    }

    override suspend fun deleteById(id: String): Boolean {
        return MnemoDatabase.withOperation {
            reminderDao.deleteById(id) > 0
        }
    }

    override suspend fun getAll(): List<ReminderItem> {
        return MnemoDatabase.withOperation {
            reminderDao.getAll().map { it.toDomainModel() }
        }
    }

    override suspend fun getByStatus(status: ReminderStatus): List<ReminderItem> {
        return MnemoDatabase.withOperation {
            reminderDao.getByStatus(status.name).map { it.toDomainModel() }
        }
    }

    override fun observeAll(): Flow<List<ReminderItem>> {
        return reminderDao.observeAll().map { entities -> entities.map { it.toDomainModel() } }
    }

    override suspend fun deleteAll() {
        MnemoDatabase.withOperation {
            reminderDao.deleteAll()
        }
    }
}
