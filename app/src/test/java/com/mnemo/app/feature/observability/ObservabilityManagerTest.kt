package com.mnemo.app.feature.observability

import android.content.ContextWrapper
import com.mnemo.app.feature.settings.AppPreferencesManager
import com.mnemo.core.database.dao.TelemetryEventDao
import com.mnemo.core.database.entity.TelemetryEventEntity
import com.mnemo.core.model.telemetry.TelemetryEventRecord
import com.mnemo.core.model.telemetry.TelemetryEventType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservabilityManagerTest {

    private class FakeTelemetryDao : TelemetryEventDao {
        val rows = mutableListOf<TelemetryEventEntity>()
        private val flow = MutableStateFlow<List<TelemetryEventEntity>>(emptyList())

        override suspend fun insert(entity: TelemetryEventEntity) {
            if (rows.none { it.eventId == entity.eventId }) {
                rows.add(entity)
                flow.value = rows.sortedByDescending { it.completedAt }
            }
        }

        override suspend fun getPendingUpload(limit: Int) =
            rows.filter { !it.uploaded }.sortedBy { it.completedAt }.take(limit)

        override suspend fun countPendingUpload() = rows.count { !it.uploaded }

        override suspend fun markUploaded(eventIds: List<String>) {
            val idSet = eventIds.toSet()
            rows.replaceAll { if (it.eventId in idSet) it.copy(uploaded = true) else it }
            flow.value = rows.sortedByDescending { it.completedAt }
        }

        override suspend fun getSince(sinceMs: Long, limit: Int) =
            rows.filter { it.completedAt >= sinceMs }.sortedByDescending { it.completedAt }.take(limit)

        override fun observeRecent(limit: Int): Flow<List<TelemetryEventEntity>> = flow

        override suspend fun trimOldUploaded(): Int = 0

        override suspend fun deleteAll(): Int {
            val c = rows.size
            rows.clear()
            flow.value = emptyList()
            return c
        }
    }

    @Test
    fun recordsRealMetricsComputesP95AndIgnoresRecursiveTelemetryEvents() = runBlocking {
        val dao = FakeTelemetryDao()
        var wallClock = 1_760_000_000_000L
        var monoNanos = 1_000_000_000L

        val mgr = ObservabilityManager(
            context = ContextWrapper(null),
            telemetryDao = dao,
            preferencesManager = AppPreferencesManager(),
            workerUrlProvider = { "" },
            transport = OfflineNoOpTelemetryTransport(),
            nowWallMs = { wallClock },
            nowNanos = { monoNanos }
        )

        val s1 = mgr.startSpan()
        monoNanos += 120_000_000L
        mgr.endSpan("LOCAL_MEMORY_SEARCH", TelemetryEventType.LOCAL_OPERATION, s1, success = true)

        val s2 = mgr.startSpan()
        monoNanos += 800_000_000L
        mgr.endSpan("CLOUD_SYNC", TelemetryEventType.HTTP_REQUEST, s2, success = false, httpStatus = 503, errorCategory = "HTTP_503")

        // Recursive events must never be recorded
        mgr.recordEvent("TELEMETRY_FLUSH", TelemetryEventType.HTTP_REQUEST, wallClock, 10L, true, 200, "NONE")
        mgr.recordEvent("HEARTBEAT", TelemetryEventType.HTTP_REQUEST, wallClock, 5L, true, 200, "NONE")

        val snap = withTimeout(5_000L) {
            mgr.snapshot.first { it.totalCount >= 2 && it.pendingUploadCount >= 2 }
        }
        assertTrue(snap.hasData)
        assertEquals(2, snap.totalCount)
        assertEquals(1, snap.httpTotalCount)
        assertEquals(1, snap.localOpsCount)
        assertEquals(1, snap.successCount)
        assertEquals(1, snap.failedCount)
        assertEquals(50.0, snap.errorRatePercent, 0.1)
        assertEquals(800L, snap.p95LatencyMs)
        assertEquals(2, snap.pendingUploadCount)
        assertTrue(snap.timelineBuckets.isNotEmpty())
        assertFalse(dao.rows.any { it.operationName == "TELEMETRY_FLUSH" || it.operationName == "HEARTBEAT" })
    }

    @Test
    fun supports24hWindowFilterAndRetainsFailedFlushUntilAcknowledged() = runBlocking {
        val dao = FakeTelemetryDao()
        val wallClock = 1_760_000_000_000L
        var monoNanos = 2_000_000_000L

        val failingTransport = object : TelemetryUploadTransport {
            override fun isSupported(): Boolean = true
            override suspend fun uploadBatch(workerBaseUrl: String, events: List<TelemetryEventRecord>) =
                TelemetryUploadOutcome(accepted = false, statusCode = 503, errorCategory = "HTTP_503", detail = "Worker unavailable")
            override suspend fun sendHeartbeat(workerBaseUrl: String, deviceId: String, sessionId: String, appFlavor: String, networkStatus: String) =
                false
        }

        val mgr = ObservabilityManager(
            context = ContextWrapper(null),
            telemetryDao = dao,
            preferencesManager = AppPreferencesManager(),
            workerUrlProvider = { "https://mnemo-cloud-api.example.workers.dev" },
            transport = failingTransport,
            nowWallMs = { wallClock },
            nowNanos = { monoNanos }
        )

        val span = mgr.startSpan()
        monoNanos += 45_000_000L
        mgr.endSpan("ENCRYPTION", TelemetryEventType.LOCAL_OPERATION, span, success = true)

        mgr.selectWindow("24h")
        val snap24h = withTimeout(5_000L) {
            mgr.snapshot.first { it.windowLabel == "24h" && it.totalCount >= 1 }
        }
        assertEquals(1, snap24h.pendingUploadCount)
        assertEquals(100.0, snap24h.successRatePercent, 0.1)

        // Opt-in OFF by default: flushPendingAsync must NOT transmit anything upstream
        var calledUpstream = false
        val spyTransport = object : TelemetryUploadTransport {
            override fun isSupported(): Boolean = true
            override suspend fun uploadBatch(workerBaseUrl: String, events: List<TelemetryEventRecord>): TelemetryUploadOutcome {
                calledUpstream = true
                return TelemetryUploadOutcome(accepted = true)
            }
            override suspend fun sendHeartbeat(workerBaseUrl: String, deviceId: String, sessionId: String, appFlavor: String, networkStatus: String): Boolean {
                calledUpstream = true
                return true
            }
        }
        val localOnlyMgr = ObservabilityManager(
            context = ContextWrapper(null),
            telemetryDao = dao,
            preferencesManager = AppPreferencesManager(),
            workerUrlProvider = { "https://mnemo-cloud-api.example.workers.dev" },
            transport = spyTransport,
            nowWallMs = { wallClock },
            nowNanos = { monoNanos }
        )
        localOnlyMgr.flushPendingAsync()
        val afterFlush = withTimeout(5_000L) {
            localOnlyMgr.snapshot.first { !it.isFlushingTelemetry && it.lastFlushMessage.isNotBlank() }
        }
        assertFalse(calledUpstream)
        assertTrue(afterFlush.lastFlushMessage.contains("OFF by default"))
    }
}
