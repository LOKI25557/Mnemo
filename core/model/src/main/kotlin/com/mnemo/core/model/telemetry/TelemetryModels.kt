package com.mnemo.core.model.telemetry

enum class TelemetryEventType {
    HTTP_REQUEST,
    LOCAL_OPERATION
}

/**
 * Strictly non-sensitive operational telemetry record.
 * Never holds user queries, transcripts, contact names, OAuth tokens, passwords, or memory contents.
 */
data class TelemetryEventRecord(
    val eventId: String,
    val deviceId: String,
    val sessionId: String,
    val operationName: String,
    val eventType: TelemetryEventType,
    val startedAt: Long,
    val completedAt: Long,
    val durationMs: Long,
    val success: Boolean,
    val httpStatus: Int? = null,
    val errorCategory: String = "NONE",
    val networkStatus: String = "UNKNOWN",
    val appFlavor: String = "hybrid",
    val uploaded: Boolean = false
)

/**
 * Lightweight, non-blocking sink injected into app & library execution paths.
 */
fun interface MnemoTelemetrySink {
    fun recordEvent(
        operationName: String,
        eventType: TelemetryEventType,
        startedAtWallMs: Long,
        durationMs: Long,
        success: Boolean,
        httpStatus: Int?,
        errorCategory: String
    )
}

/**
 * Lightweight process-wide telemetry sink bridge wired by [com.mnemo.app.di.AppContainer].
 */
object MnemoTelemetry {
    @Volatile
    var sink: MnemoTelemetrySink? = null

    fun record(
        operationName: String,
        eventType: TelemetryEventType,
        startedAtWallMs: Long,
        startedNanos: Long,
        success: Boolean,
        httpStatus: Int? = null,
        errorCategory: String = "NONE",
        overrideSink: MnemoTelemetrySink? = null
    ) {
        val active = overrideSink ?: sink ?: return
        val durationMs = ((System.nanoTime() - startedNanos) / 1_000_000L).coerceAtLeast(0L)
        active.recordEvent(
            operationName = operationName,
            eventType = eventType,
            startedAtWallMs = startedAtWallMs,
            durationMs = durationMs,
            success = success,
            httpStatus = httpStatus,
            errorCategory = errorCategory
        )
    }
}
