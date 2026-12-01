package com.mnemo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "connector_settings",
    indices = [
        Index(value = ["enabled"])
    ]
)
data class ConnectorSettingEntity(
    @PrimaryKey
    @ColumnInfo(name = "connector_id")
    val connectorId: String,

    @ColumnInfo(name = "enabled")
    val enabled: Boolean = false,

    @ColumnInfo(name = "allowlist_json")
    val allowlistJson: String = "[]",

    @ColumnInfo(name = "denylist_json")
    val denylistJson: String = "[]",

    @ColumnInfo(name = "exclude_sensitive")
    val excludeSensitive: Boolean = true,

    @ColumnInfo(name = "last_sync_at")
    val lastSyncAt: Long? = null,

    @ColumnInfo(name = "last_error")
    val lastError: String? = null,

    @ColumnInfo(name = "config_json")
    val configJson: String = "{}"
)
