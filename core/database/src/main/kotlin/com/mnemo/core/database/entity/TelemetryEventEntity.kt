package com.mnemo.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mnemo.core.model.telemetry.TelemetryEventRecord
import com.mnemo.core.model.telemetry.TelemetryEventType

@Entity(
    tableName = "telemetry_events",
    indices = [
        Index(value = ["uploaded", "completed_at"]),
        Index(value = ["completed_at"])
    ]
)
data class TelemetryEventEntity(
    @PrimaryKey
    @ColumnInfo(name = "event_id")
    val eventId: String,

    @ColumnInfo(name = "device_id")
    val deviceId: String,

    @ColumnInfo(name = "session_id")
    val sessionId: String,

    @ColumnInfo(name = "operation_name")
    val operationName: String,

    @ColumnInfo(name = "event_type")
    val eventType: String,

    @ColumnInfo(name = "started_at")
    val startedAt: Long,

    @ColumnInfo(name = "completed_at")
    val completedAt: Long,

    @ColumnInfo(name = "duration_ms")
    val durationMs: Long,

    @ColumnInfo(name = "success")
    val success: Boolean,

    @ColumnInfo(name = "http_status")
    val httpStatus: Int? = null,

    @ColumnInfo(name = "error_category")
    val errorCategory: String = "NONE",

    @ColumnInfo(name = "network_status")
    val networkStatus: String = "UNKNOWN",

    @ColumnInfo(name = "app_flavor")
    val appFlavor: String = "hybrid",

    @ColumnInfo(name = "uploaded")
    val uploaded: Boolean = false
) {
    fun toDomainModel(): TelemetryEventRecord = TelemetryEventRecord(
        eventId = eventId,
        deviceId = deviceId,
        sessionId = sessionId,
        operationName = operationName,
        eventType = runCatching { TelemetryEventType.valueOf(eventType) }
            .getOrDefault(TelemetryEventType.LOCAL_OPERATION),
        startedAt = startedAt,
        completedAt = completedAt,
        durationMs = durationMs,
        success = success,
        httpStatus = httpStatus,
        errorCategory = errorCategory,
        networkStatus = networkStatus,
        appFlavor = appFlavor,
        uploaded = uploaded
    )

    companion object {
        fun fromDomainModel(rec: TelemetryEventRecord): TelemetryEventEntity = TelemetryEventEntity(
            eventId = rec.eventId,
            deviceId = rec.deviceId,
            sessionId = rec.sessionId,
            operationName = rec.operationName,
            eventType = rec.eventType.name,
            startedAt = rec.startedAt,
            completedAt = rec.completedAt,
            durationMs = rec.durationMs.coerceAtLeast(0L),
            success = rec.success,
            httpStatus = rec.httpStatus,
            errorCategory = rec.errorCategory.take(48),
            networkStatus = rec.networkStatus.take(32),
            appFlavor = rec.appFlavor,
            uploaded = rec.uploaded
        )
    }
}
