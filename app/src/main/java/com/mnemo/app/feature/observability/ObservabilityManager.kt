package com.mnemo.app.feature.observability

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import com.mnemo.app.BuildConfig
import com.mnemo.app.feature.settings.AppPreferencesManager
import com.mnemo.core.database.MnemoDatabase
import com.mnemo.core.database.dao.TelemetryEventDao
import com.mnemo.core.database.entity.TelemetryEventEntity
import com.mnemo.core.model.telemetry.MnemoTelemetrySink
import com.mnemo.core.model.telemetry.TelemetryEventRecord
import com.mnemo.core.model.telemetry.TelemetryEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.math.ceil

data class TelemetryUploadOutcome(
    val accepted: Boolean,
    val statusCode: Int? = null,
    val acceptedCount: Int = 0,
    val errorCategory: String = "NONE",
    val detail: String = ""
)

data class CloudHealthProbeResult(
    val workerReachable: Boolean,
    val d1Connected: Boolean,
    val statusCode: Int? = null,
    val latencyMs: Long? = null,
    val detail: String = ""
)

enum class CloudConnectivityState {
    OFFLINE_BUILD,
    OFFLINE,
    INTERNET_AVAILABLE,
    CHECKING_CLOUD,
    CLOUD_CONNECTED,
    CLOUD_UNAVAILABLE
}

data class TelemetryBucketPoint(
    val bucketStartMs: Long,
    val localOps: Int,
    val cloudOps: Int,
    val successOps: Int,
    val failedOps: Int,
    val syncOps: Int
) {
    val totalOps: Int get() = localOps + cloudOps
}

data class ObservabilityCloudSummary(
    val isHybridBuild: Boolean = BuildConfig.IS_HYBRID_FLAVOR,
    val isSignedIn: Boolean = false,
    val accountEmail: String? = null,
    val isArchivingEnabled: Boolean = false,
    val syncStatusLabel: String = "Idle",
    val lastSyncAtMs: Long? = null,
    val lastSyncMessage: String = "",
    val pendingMemoryUploads: Int = 0,
    val archivedMemoriesCount: Int = 0,
    val cloudUsedBytes: Long = 0L,
    val cloudQuotaBytes: Long = 25L * 1024L * 1024L,
    val localOnlyCount: Int = 0,
    val cloudEligibleCount: Int = 0,
    val waitingRetentionCount: Int = 0,
    val blockedUploadAttempts: Int = 0,
    val retentionDays: Int = 7,
    val nextScheduledCheckMs: Long? = null,
    val isCloudObservabilityEnabled: Boolean = false,
    val encryptionActive: Boolean = true,
    val isSyncingNow: Boolean = false
)

interface TelemetryUploadTransport {
    fun isSupported(): Boolean
    suspend fun checkHealth(workerBaseUrl: String): CloudHealthProbeResult =
        CloudHealthProbeResult(workerReachable = false, d1Connected = false, detail = "Offline build")
    suspend fun uploadBatch(workerBaseUrl: String, events: List<TelemetryEventRecord>): TelemetryUploadOutcome
    suspend fun sendHeartbeat(
        workerBaseUrl: String,
        deviceId: String,
        sessionId: String,
        appFlavor: String,
        networkStatus: String
    ): Boolean
}

class OfflineNoOpTelemetryTransport : TelemetryUploadTransport {
    override fun isSupported(): Boolean = false
    override suspend fun uploadBatch(workerBaseUrl: String, events: List<TelemetryEventRecord>): TelemetryUploadOutcome =
        TelemetryUploadOutcome(accepted = false, errorCategory = "OFFLINE_FLAVOR", detail = "Offline build never transmits telemetry")
    override suspend fun sendHeartbeat(
        workerBaseUrl: String,
        deviceId: String,
        sessionId: String,
        appFlavor: String,
        networkStatus: String
    ): Boolean = false
}

data class OperationBreakdownRow(
    val operationName: String,
    val eventType: TelemetryEventType,
    val totalCount: Int,
    val successCount: Int,
    val failedCount: Int,
    val avgLatencyMs: Double
)

data class LocalObservabilitySnapshot(
    val windowLabel: String = "15m",
    val hasData: Boolean = false,
    val httpRequestsPerMinute: Int = 0,
    val allOpsPerMinute: Int = 0,
    val totalCount: Int = 0,
    val httpTotalCount: Int = 0,
    val httpSuccessCount: Int = 0,
    val httpFailedCount: Int = 0,
    val localOpsCount: Int = 0,
    val successCount: Int = 0,
    val failedCount: Int = 0,
    val successRatePercent: Double = 0.0,
    val errorRatePercent: Double = 0.0,
    val avgLatencyMs: Double? = null,
    val p95LatencyMs: Long? = null,
    val pendingUploadCount: Int = 0,
    val isFlushingTelemetry: Boolean = false,
    val lastFlushAtMs: Long? = null,
    val lastFlushSucceeded: Boolean? = null,
    val lastFlushMessage: String = "",
    val networkStatus: String = "UNKNOWN",
    val cloudConnectivityState: CloudConnectivityState =
        if (BuildConfig.IS_HYBRID_FLAVOR) CloudConnectivityState.OFFLINE else CloudConnectivityState.OFFLINE_BUILD,
    val d1Connected: Boolean = false,
    val workerHealthLatencyMs: Long? = null,
    val cloudHealthDetail: String = "",
    val workerHostLabel: String = "",
    val deviceId: String = "",
    val sessionId: String = "",
    val appFlavor: String = if (BuildConfig.IS_HYBRID_FLAVOR) "hybrid" else "offline",
    val timelineBuckets: List<TelemetryBucketPoint> = emptyList(),
    val breakdown: List<OperationBreakdownRow> = emptyList(),
    val recentLogs: List<TelemetryEventRecord> = emptyList(),
    val cloudSummary: ObservabilityCloudSummary = ObservabilityCloudSummary()
)

/**
 * Offline-first operational observability manager backed by encrypted SQLCipher storage (`telemetry_events`),
 * real Cloudflare `/health` + D1 connectivity probes, and telemetry queue synchronization.
 */
class ObservabilityManager(
    private val context: Context,
    private val telemetryDao: TelemetryEventDao?,
    private val preferencesManager: AppPreferencesManager,
    private val workerUrlProvider: () -> String,
    private val transport: TelemetryUploadTransport = OfflineNoOpTelemetryTransport(),
    private val nowWallMs: () -> Long = System::currentTimeMillis,
    private val nowNanos: () -> Long = System::nanoTime,
    private val cloudSummaryProvider: (suspend () -> ObservabilityCloudSummary)? = null,
    private val onSyncNowProvider: (suspend () -> String)? = null
) : MnemoTelemetrySink {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val flushMutex = Mutex()
    private val deviceId: String = loadOrCreateAnonymousDeviceId()
    private val sessionId: String = "sess_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    private val _selectedWindow = MutableStateFlow("15m")
    private val _snapshot = MutableStateFlow(
        LocalObservabilitySnapshot(
            deviceId = deviceId,
            sessionId = sessionId,
            networkStatus = currentNetworkStatus(),
            workerHostLabel = extractHostLabel(workerUrlProvider())
        )
    )
    val snapshot: StateFlow<LocalObservabilitySnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var heartbeatJob: Job? = null

    @Volatile
    private var lastFlushAtMs: Long? = null

    @Volatile
    private var lastFlushSucceeded: Boolean? = null

    @Volatile
    private var lastFlushMessage: String = ""

    @Volatile
    private var isFlushing: Boolean = false

    @Volatile
    private var isSyncingCloudNow: Boolean = false

    @Volatile
    private var lastCloudSyncBanner: String = ""

    @Volatile
    private var lastHealthProbeAtMs: Long = 0L

    @Volatile
    private var lastHealthProbe: CloudHealthProbeResult? = null

    fun startSpan(): Pair<Long, Long> = nowNanos() to nowWallMs()

    fun endSpan(
        operationName: String,
        eventType: TelemetryEventType,
        startedSpan: Pair<Long, Long>,
        success: Boolean,
        httpStatus: Int? = null,
        errorCategory: String = "NONE"
    ) {
        val elapsedMs = ((nowNanos() - startedSpan.first) / 1_000_000L).coerceAtLeast(0L)
        recordEvent(
            operationName = operationName,
            eventType = eventType,
            startedAtWallMs = startedSpan.second,
            durationMs = elapsedMs,
            success = success,
            httpStatus = httpStatus,
            errorCategory = errorCategory
        )
    }

    override fun recordEvent(
        operationName: String,
        eventType: TelemetryEventType,
        startedAtWallMs: Long,
        durationMs: Long,
        success: Boolean,
        httpStatus: Int?,
        errorCategory: String
    ) {
        val cleanOp = operationName.trim().uppercase()
        if (cleanOp.isBlank() ||
            cleanOp.startsWith("TELEMETRY_") ||
            cleanOp.startsWith("OBSERVABILITY_") ||
            cleanOp == "HEARTBEAT"
        ) {
            return
        }

        val completedWallMs = startedAtWallMs + durationMs.coerceAtLeast(0L)
        val record = TelemetryEventRecord(
            eventId = "ev_${UUID.randomUUID().toString().replace("-", "")}",
            deviceId = deviceId,
            sessionId = sessionId,
            operationName = cleanOp,
            eventType = eventType,
            startedAt = startedAtWallMs,
            completedAt = completedWallMs,
            durationMs = durationMs.coerceAtLeast(0L),
            success = success,
            httpStatus = httpStatus,
            errorCategory = errorCategory.ifBlank { if (success) "NONE" else "ERROR" }.take(48),
            networkStatus = currentNetworkStatus(),
            appFlavor = if (BuildConfig.IS_HYBRID_FLAVOR) "hybrid" else "offline",
            uploaded = false
        )

        scope.launch {
            persistRecord(record)
            refreshSnapshotInternal()
            // Strict privacy default: NEVER auto-transmit telemetry unless user explicitly opted in
            if (preferencesManager.state.value.isCloudObservabilityEnabled && transport.isSupported() && isOnline()) {
                flushPendingInternal()
                refreshSnapshotInternal()
            }
        }
    }

    fun selectWindow(windowLabel: String) {
        val clean = if (windowLabel in SUPPORTED_WINDOWS) windowLabel else "15m"
        _selectedWindow.value = clean
        refreshAsync(verifyCloud = false)
    }

    fun refreshAsync(verifyCloud: Boolean = true) {
        scope.launch {
            if (verifyCloud) {
                verifyCloudHealthInternal(force = false)
            }
            refreshSnapshotInternal()
        }
    }

    fun verifyCloudHealthNowAsync() {
        scope.launch {
            _snapshot.update {
                if (transport.isSupported()) it.copy(cloudConnectivityState = CloudConnectivityState.CHECKING_CLOUD) else it
            }
            verifyCloudHealthInternal(force = true)
            refreshSnapshotInternal()
        }
    }

    fun flushPendingAsync() {
        scope.launch {
            isFlushing = true
            val initialMsg = when {
                !transport.isSupported() -> "Offline build: cloud telemetry disabled"
                !preferencesManager.state.value.isCloudObservabilityEnabled ->
                    "Cloud observability is OFF by default — telemetry remains strictly local"
                else -> "Uploading telemetry queue…"
            }
            _snapshot.update { it.copy(isFlushingTelemetry = true, lastFlushMessage = initialMsg) }
            flushPendingInternal()
            isFlushing = false
            verifyCloudHealthInternal(force = false)
            refreshSnapshotInternal()
        }
    }

    fun setCloudObservabilityEnabled(enabled: Boolean) {
        preferencesManager.setCloudObservabilityEnabled(enabled)
        if (enabled && transport.isSupported()) {
            flushPendingAsync()
        } else {
            lastFlushMessage = "Cloud observability OFF — telemetry stays strictly local"
            refreshAsync(verifyCloud = false)
        }
    }

    fun triggerCloudSyncNowAsync() {
        val runner = onSyncNowProvider ?: return
        if (isSyncingCloudNow) return
        scope.launch {
            isSyncingCloudNow = true
            refreshSnapshotInternal()
            val message = runCatching { runner.invoke() }
                .getOrElse { err -> "Sync failed: ${err.message ?: err.javaClass.simpleName}" }
            lastCloudSyncBanner = message
            isSyncingCloudNow = false
            verifyCloudHealthInternal(force = true)
            flushPendingInternal()
            refreshSnapshotInternal()
        }
    }

    fun startForegroundHeartbeat() {
        refreshAsync(verifyCloud = false)
        if (!transport.isSupported()) return
        if (heartbeatJob?.isActive == true) return
        heartbeatJob = scope.launch {
            while (isActive) {
                if (preferencesManager.state.value.isCloudObservabilityEnabled) {
                    val url = workerUrlProvider().trim().trimEnd('/')
                    if (url.isNotBlank() && isOnline()) {
                        // Send anonymous aggregate bucket token instead of persistent device/session ID
                        transport.sendHeartbeat(
                            workerBaseUrl = url,
                            deviceId = ANON_AGG_DEVICE_ID,
                            sessionId = ANON_AGG_SESSION_ID,
                            appFlavor = if (BuildConfig.IS_HYBRID_FLAVOR) "hybrid" else "offline",
                            networkStatus = "AGGREGATE"
                        )
                        flushPendingInternal()
                    }
                }
                refreshSnapshotInternal()
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    fun stopForegroundHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    fun getDashboardUrl(): String {
        val base = workerUrlProvider().trim().trimEnd('/')
        return if (base.isBlank()) "" else "$base/dashboard"
    }

    private suspend fun verifyCloudHealthInternal(force: Boolean) {
        if (!transport.isSupported()) return
        val now = nowWallMs()
        if (!force && (now - lastHealthProbeAtMs) < HEALTH_PROBE_MIN_INTERVAL_MS && lastHealthProbe != null) {
            return
        }
        if (!isOnline()) {
            lastHealthProbe = CloudHealthProbeResult(false, false, detail = "Device offline")
            lastHealthProbeAtMs = now
            return
        }
        val url = workerUrlProvider().trim().trimEnd('/')
        val probe = transport.checkHealth(url)
        lastHealthProbe = probe
        lastHealthProbeAtMs = now
    }

    private suspend fun persistRecord(record: TelemetryEventRecord) {
        val dao = telemetryDao ?: return
        runCatching {
            MnemoDatabase.withOperation {
                dao.insert(TelemetryEventEntity.fromDomainModel(record))
                dao.trimOldUploaded()
            }
        }
    }

    private suspend fun flushPendingInternal() {
        if (!transport.isSupported()) {
            lastFlushMessage = "Offline build: cloud telemetry disabled"
            return
        }
        if (!preferencesManager.state.value.isCloudObservabilityEnabled) {
            lastFlushAtMs = nowWallMs()
            lastFlushSucceeded = false
            lastFlushMessage = "Cloud observability is OFF by default — telemetry remains strictly local"
            return
        }
        if (!isOnline()) {
            lastFlushAtMs = nowWallMs()
            lastFlushSucceeded = false
            lastFlushMessage = "Device offline — queue preserved locally"
            return
        }
        val dao = telemetryDao ?: return
        val url = workerUrlProvider().trim().trimEnd('/')
        if (url.isBlank()) {
            lastFlushAtMs = nowWallMs()
            lastFlushSucceeded = false
            lastFlushMessage = "Worker URL not configured"
            return
        }

        flushMutex.withLock {
            var totalUploaded = 0
            var loops = 0
            var lastOutcome: TelemetryUploadOutcome? = null

            while (loops < 5) {
                loops++
                val pending = runCatching {
                    MnemoDatabase.withOperation { dao.getPendingUpload(limit = 50).map { it.toDomainModel() } }
                }.getOrDefault(emptyList())
                if (pending.isEmpty()) break

                val outcome = runCatching { transport.uploadBatch(url, pending) }
                    .getOrElse { e ->
                        TelemetryUploadOutcome(
                            accepted = false,
                            errorCategory = e.javaClass.simpleName,
                            detail = e.javaClass.simpleName
                        )
                    }
                lastOutcome = outcome
                if (outcome.accepted) {
                    totalUploaded += pending.size
                    runCatching {
                        MnemoDatabase.withOperation {
                            dao.markUploaded(pending.map { it.eventId })
                        }
                    }
                } else {
                    break
                }
            }

            lastFlushAtMs = nowWallMs()
            when {
                lastOutcome == null -> {
                    lastFlushSucceeded = true
                    lastFlushMessage = "Queue empty — all telemetry synced"
                }
                lastOutcome.accepted -> {
                    runCatching {
                        transport.sendHeartbeat(
                            workerBaseUrl = url,
                            deviceId = ANON_AGG_DEVICE_ID,
                            sessionId = ANON_AGG_SESSION_ID,
                            appFlavor = if (BuildConfig.IS_HYBRID_FLAVOR) "hybrid" else "offline",
                            networkStatus = "AGGREGATE"
                        )
                    }
                    lastFlushSucceeded = true
                    lastFlushMessage = "Flushed $totalUploaded telemetry event(s) to D1"
                }
                else -> {
                    lastFlushSucceeded = false
                    lastFlushMessage = "Flush retained for retry (${lastOutcome.errorCategory}): ${lastOutcome.detail}"
                }
            }
        }
    }

    private suspend fun refreshSnapshotInternal() {
        val dao = telemetryDao ?: return
        val winLabel = _selectedWindow.value
        val (windowMs, bucketCount) = when (winLabel) {
            "1m" -> 60_000L to 6
            "5m" -> 5 * 60_000L to 6
            "1h" -> 60 * 60_000L to 8
            "24h" -> 24 * 60 * 60_000L to 8
            else -> 15 * 60_000L to 8
        }
        val now = nowWallMs()
        val cutoff = now - windowMs
        val oneMinCutoff = now - 60_000L

        val events = runCatching {
            MnemoDatabase.withOperation {
                dao.getSince(cutoff, limit = 1000).map { it.toDomainModel() }
            }
        }.getOrDefault(emptyList())

        val pendingCount = runCatching {
            MnemoDatabase.withOperation { dao.countPendingUpload() }
        }.getOrDefault(0)

        val httpEvents = events.filter { it.eventType == TelemetryEventType.HTTP_REQUEST }
        val localCount = events.size - httpEvents.size
        val successCount = events.count { it.success }
        val failedCount = events.size - successCount
        val errPct = if (events.isNotEmpty()) {
            (failedCount.toDouble() / events.size.toDouble()) * 100.0
        } else 0.0
        val okPct = if (events.isNotEmpty()) {
            (successCount.toDouble() / events.size.toDouble()) * 100.0
        } else 0.0

        val sortedDurations = events.map { it.durationMs }.sorted()
        val avgMs = if (sortedDurations.isNotEmpty()) sortedDurations.average() else null
        val p95Ms = computeP95(sortedDurations)

        val breakdown = events.groupBy { it.operationName to it.eventType }
            .map { (key, list) ->
                val okCnt = list.count { it.success }
                OperationBreakdownRow(
                    operationName = key.first,
                    eventType = key.second,
                    totalCount = list.size,
                    successCount = okCnt,
                    failedCount = list.size - okCnt,
                    avgLatencyMs = list.map { it.durationMs }.average()
                )
            }
            .sortedByDescending { it.totalCount }

        val timelineBuckets = buildTimelineBuckets(events, cutoff, now, bucketCount)

        val netStatus = currentNetworkStatus()
        val online = netStatus.startsWith("ONLINE")
        val probe = lastHealthProbe
        val cloudState = when {
            !transport.isSupported() -> CloudConnectivityState.OFFLINE_BUILD
            !online -> CloudConnectivityState.OFFLINE
            probe == null -> CloudConnectivityState.INTERNET_AVAILABLE
            probe.workerReachable && probe.d1Connected -> CloudConnectivityState.CLOUD_CONNECTED
            else -> CloudConnectivityState.CLOUD_UNAVAILABLE
        }

        val cloudSummary = runCatching {
            cloudSummaryProvider?.invoke()
        }.getOrNull()?.let { summary ->
            val resolvedSyncMsg = lastCloudSyncBanner.ifBlank { summary.lastSyncMessage }
            val resolvedSyncLabel = when {
                isSyncingCloudNow -> "Synchronizing…"
                !summary.isHybridBuild -> "Offline build (local only)"
                !online -> "Offline"
                !summary.isSignedIn -> "Authentication required"
                !summary.isArchivingEnabled -> "Cloud archive paused"
                else -> summary.syncStatusLabel
            }
            summary.copy(
                syncStatusLabel = resolvedSyncLabel,
                lastSyncMessage = resolvedSyncMsg,
                isSyncingNow = isSyncingCloudNow
            )
        } ?: ObservabilityCloudSummary(isSyncingNow = isSyncingCloudNow)

        _snapshot.value = LocalObservabilitySnapshot(
            windowLabel = winLabel,
            hasData = events.isNotEmpty(),
            httpRequestsPerMinute = httpEvents.count { it.completedAt >= oneMinCutoff },
            allOpsPerMinute = events.count { it.completedAt >= oneMinCutoff },
            totalCount = events.size,
            httpTotalCount = httpEvents.size,
            httpSuccessCount = httpEvents.count { it.success },
            httpFailedCount = httpEvents.count { !it.success },
            localOpsCount = localCount,
            successCount = successCount,
            failedCount = failedCount,
            successRatePercent = okPct,
            errorRatePercent = errPct,
            avgLatencyMs = avgMs,
            p95LatencyMs = p95Ms,
            pendingUploadCount = pendingCount,
            isFlushingTelemetry = isFlushing,
            lastFlushAtMs = lastFlushAtMs,
            lastFlushSucceeded = lastFlushSucceeded,
            lastFlushMessage = lastFlushMessage,
            networkStatus = netStatus,
            cloudConnectivityState = cloudState,
            d1Connected = probe?.d1Connected == true,
            workerHealthLatencyMs = probe?.latencyMs,
            cloudHealthDetail = probe?.detail.orEmpty(),
            workerHostLabel = extractHostLabel(workerUrlProvider()),
            deviceId = deviceId,
            sessionId = sessionId,
            appFlavor = if (BuildConfig.IS_HYBRID_FLAVOR) "hybrid" else "offline",
            timelineBuckets = timelineBuckets,
            breakdown = breakdown,
            recentLogs = events.take(80),
            cloudSummary = cloudSummary
        )
    }

    private fun buildTimelineBuckets(
        events: List<TelemetryEventRecord>,
        cutoff: Long,
        now: Long,
        bucketCount: Int
    ): List<TelemetryBucketPoint> {
        if (events.isEmpty()) return emptyList()
        val span = (now - cutoff).coerceAtLeast(1L)
        val bucketMs = (span / bucketCount).coerceAtLeast(1L)
        val buckets = (0 until bucketCount).map { idx ->
            TelemetryBucketPoint(
                bucketStartMs = cutoff + idx * bucketMs,
                localOps = 0,
                cloudOps = 0,
                successOps = 0,
                failedOps = 0,
                syncOps = 0
            )
        }.toMutableList()

        for (ev in events) {
            val rawIdx = ((ev.completedAt - cutoff) / bucketMs).toInt()
            val idx = rawIdx.coerceIn(0, bucketCount - 1)
            val cur = buckets[idx]
            val isCloud = ev.eventType == TelemetryEventType.HTTP_REQUEST
            val isSync = ev.operationName.contains("SYNC") ||
                ev.operationName.contains("CLOUD_UPLOAD") ||
                ev.operationName.contains("CLOUD_DOWNLOAD")
            buckets[idx] = cur.copy(
                localOps = cur.localOps + if (!isCloud) 1 else 0,
                cloudOps = cur.cloudOps + if (isCloud) 1 else 0,
                successOps = cur.successOps + if (ev.success) 1 else 0,
                failedOps = cur.failedOps + if (!ev.success) 1 else 0,
                syncOps = cur.syncOps + if (isSync) 1 else 0
            )
        }
        return buckets
    }

    private fun computeP95(sortedAsc: List<Long>): Long? {
        if (sortedAsc.isEmpty()) return null
        val idx = (ceil(0.95 * sortedAsc.size).toInt() - 1).coerceIn(0, sortedAsc.lastIndex)
        return sortedAsc[idx]
    }

    private fun loadOrCreateAnonymousDeviceId(): String {
        val prefs = runCatching {
            context.getSharedPreferences("mnemo_telemetry_id", Context.MODE_PRIVATE)
        }.getOrNull()
        val existing = runCatching { prefs?.getString("anon_device_id", null) }.getOrNull()
        if (!existing.isNullOrBlank()) return existing
        val created = "dev_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        runCatching { prefs?.edit()?.putString("anon_device_id", created)?.apply() }
        return created
    }

    private fun extractHostLabel(rawUrl: String): String {
        return rawUrl.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore("/")
            .ifBlank { "unconfigured" }
    }

    private fun isOnline(): Boolean = currentNetworkStatus().startsWith("ONLINE")

    fun currentNetworkStatus(): String {
        val airplane = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        }.getOrDefault(false)
        if (airplane) return "AIRPLANE_MODE"

        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "UNKNOWN"
            val net = cm.activeNetwork ?: return "OFFLINE"
            val caps = cm.getNetworkCapabilities(net) ?: return "OFFLINE"
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return "OFFLINE"
            }
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "ONLINE_WIFI"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "ONLINE_CELLULAR"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ONLINE_ETHERNET"
                else -> "ONLINE"
            }
        }.getOrDefault("UNKNOWN")
    }

    companion object {
        const val HEARTBEAT_INTERVAL_MS = 15_000L
        const val HEALTH_PROBE_MIN_INTERVAL_MS = 15_000L
        const val ANON_AGG_DEVICE_ID = "anon_aggregate"
        const val ANON_AGG_SESSION_ID = "agg_session"
        val SUPPORTED_WINDOWS = listOf("1m", "5m", "15m", "1h", "24h")
    }
}
