package com.mnemo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus

@Entity(
    tableName = "reminders",
    indices = [
        Index(value = ["status"]),
        Index(value = ["due_at"])
    ]
)
data class ReminderEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "notes")
    val notes: String = "",

    @ColumnInfo(name = "due_at")
    val dueAt: Long? = null,

    @ColumnInfo(name = "status")
    val status: String = ReminderStatus.PENDING.name,

    @ColumnInfo(name = "source_memory_id")
    val sourceMemoryId: String? = null,

    @ColumnInfo(name = "source_uri")
    val sourceUri: String = "",

    @ColumnInfo(name = "person_name")
    val personName: String? = null,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDomainModel(): ReminderItem {
        val resolvedStatus = try {
            ReminderStatus.valueOf(status)
        } catch (_: Exception) {
            ReminderStatus.PENDING
        }
        return ReminderItem(
            id = id,
            title = title,
            notes = notes,
            dueAt = dueAt,
            status = resolvedStatus,
            sourceMemoryId = sourceMemoryId,
            sourceUri = sourceUri,
            personName = personName,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    companion object {
        fun fromDomainModel(item: ReminderItem): ReminderEntity {
            return ReminderEntity(
                id = item.id,
                title = item.title,
                notes = item.notes,
                dueAt = item.dueAt,
                status = item.status.name,
                sourceMemoryId = item.sourceMemoryId,
                sourceUri = item.sourceUri,
                personName = item.personName,
                createdAt = item.createdAt,
                updatedAt = item.updatedAt
            )
        }
    }
}
