package com.mnemo.app.feature.observability

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mnemo.app.ui.components.ObsidianCircleIconButton
import com.mnemo.app.ui.theme.Amber500
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.Rose500
import com.mnemo.core.model.telemetry.TelemetryEventRecord
import com.mnemo.core.model.telemetry.TelemetryEventType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ActivityLogFilter(val label: String) {
    ALL("All"),
    LOCAL("Local"),
    CLOUD("Cloud"),
    ERRORS("Errors"),
    SYNC("Sync")
}

@Composable
fun ObservabilityScreen(
    observabilityManager: ObservabilityManager,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val snap by observabilityManager.snapshot.collectAsStateWithLifecycle()
    val dashboardUrl = observabilityManager.getDashboardUrl()
    var logFilter by remember { mutableStateOf(ActivityLogFilter.ALL) }
    var diagnosticsExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        observabilityManager.refreshAsync(verifyCloud = true)
    }

    val isOnline = snap.networkStatus.startsWith("ONLINE")
    val filteredLogs = remember(snap.recentLogs, logFilter) {
        when (logFilter) {
            ActivityLogFilter.ALL -> snap.recentLogs
            ActivityLogFilter.LOCAL -> snap.recentLogs.filter { it.eventType == TelemetryEventType.LOCAL_OPERATION }
            ActivityLogFilter.CLOUD -> snap.recentLogs.filter { it.eventType == TelemetryEventType.HTTP_REQUEST }
            ActivityLogFilter.ERRORS -> snap.recentLogs.filter { !it.success }
            ActivityLogFilter.SYNC -> snap.recentLogs.filter {
                it.operationName.contains("SYNC") ||
                    it.operationName.contains("CLOUD_UPLOAD") ||
                    it.operationName.contains("CLOUD_DOWNLOAD")
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Header
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        ObsidianCircleIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            onClick = onNavigateBack
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusBadge(
                                text = snap.appFlavor.uppercase(),
                                container = MaterialTheme.colorScheme.primaryContainer,
                                content = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            StatusBadge(
                                text = formatNetworkLabel(snap.networkStatus),
                                container = if (isOnline) Emerald500.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                                content = if (isOnline) Emerald500 else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = "Mnemo Observability",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Privacy-safe real-time health, latency, encrypted sync & local diagnostics",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Verified Cloud + D1 pill bar
                    CloudConnectivityBanner(
                        state = snap.cloudConnectivityState,
                        d1Connected = snap.d1Connected,
                        latencyMs = snap.workerHealthLatencyMs,
                        detail = snap.cloudHealthDetail,
                        onVerifyClick = { observabilityManager.verifyCloudHealthNowAsync() }
                    )

                    // Time filters (1m, 5m, 15m, 1h, 24h)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ObservabilityManager.SUPPORTED_WINDOWS.forEach { win ->
                            FilterChip(
                                selected = snap.windowLabel == win,
                                onClick = { observabilityManager.selectWindow(win) },
                                label = { Text(win) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }

                    // Cloud Telemetry Opt-In Switch (push queued zero-PII events to Cloudflare D1)
                    if (snap.appFlavor == "hybrid") {
                        ThemedCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = "Sync Telemetry to Cloud (Zero-PII)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (snap.cloudSummary.isCloudObservabilityEnabled) {
                                            "Enabled · Anonymous aggregate latencies & counts sync to Cloudflare D1"
                                        } else {
                                            "Off by default (${snap.pendingUploadCount} queued locally). Toggle ON to push to cloud dashboard."
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = snap.cloudSummary.isCloudObservabilityEnabled,
                                    onCheckedChange = { observabilityManager.setCloudObservabilityEnabled(it) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = Emerald500
                                    )
                                )
                            }
                        }
                    }

                    // Actions strip: Refresh Local, Flush Queue, Web Dashboard
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { observabilityManager.refreshAsync(verifyCloud = true) },
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Refresh Local")
                        }

                        if (snap.appFlavor == "hybrid") {
                            Button(
                                onClick = { observabilityManager.flushPendingAsync() },
                                enabled = snap.cloudSummary.isCloudObservabilityEnabled && isOnline && !snap.isFlushingTelemetry && snap.pendingUploadCount > 0,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                if (snap.isFlushingTelemetry) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(
                                    if (snap.cloudSummary.isCloudObservabilityEnabled) {
                                        "Flush Queue (${snap.pendingUploadCount})"
                                    } else {
                                        "Telemetry Local (${snap.pendingUploadCount})"
                                    }
                                )
                            }

                            if (dashboardUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(dashboardUrl)))
                                        }
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Web UI")
                                }
                            }
                        }
                    }

                    if (snap.lastFlushMessage.isNotBlank()) {
                        Text(
                            text = snap.lastFlushMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (snap.lastFlushSucceeded == false) Amber500 else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // 2. Cloud Synchronization Overview
            item {
                val cs = snap.cloudSummary
                ThemedCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (snap.cloudConnectivityState == CloudConnectivityState.CLOUD_CONNECTED) {
                                    Icons.Default.CloudDone
                                } else {
                                    Icons.Default.CloudOff
                                },
                                contentDescription = null,
                                tint = if (snap.cloudConnectivityState == CloudConnectivityState.CLOUD_CONNECTED) {
                                    Emerald500
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                            )
                            Column {
                                Text(
                                    text = "Cloud Synchronization",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = cs.syncStatusLabel + (cs.accountEmail?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (cs.isHybridBuild) {
                            Button(
                                onClick = { observabilityManager.triggerCloudSyncNowAsync() },
                                enabled = isOnline && cs.isSignedIn && cs.isArchivingEnabled && !cs.isSyncingNow,
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                if (cs.isSyncingNow) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
                                }
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync Now", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        KpiMetricTile("Archived", "${cs.archivedMemoriesCount}", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                        KpiMetricTile("Waiting Retention", "${cs.waitingRetentionCount}", Amber500, Modifier.weight(1f))
                        KpiMetricTile("Pending Sync", "${cs.pendingMemoryUploads}", if (cs.pendingMemoryUploads > 0) Amber500 else MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        KpiMetricTile(
                            "Last Sync",
                            cs.lastSyncAtMs?.let { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(it)) } ?: "Never",
                            MaterialTheme.colorScheme.onSurface,
                            Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Retention: ${if (cs.retentionDays < 0) "Never" else "${cs.retentionDays}d"} · Blocked Uploads: ${cs.blockedUploadAttempts} · Next Check: ${cs.nextScheduledCheckMs?.let { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(it)) } ?: "Manual / 24h schedule"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    val usedKb = cs.cloudUsedBytes / 1024L
                    val quotaMb = (cs.cloudQuotaBytes / (1024L * 1024L)).coerceAtLeast(1L)
                    val progress = if (cs.cloudQuotaBytes > 0L) {
                        (cs.cloudUsedBytes.toFloat() / cs.cloudQuotaBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Cloudflare D1 Archive Quota", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("$usedKb KB / $quotaMb MB", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )

                    if (cs.lastSyncMessage.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = cs.lastSyncMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // 3. Privacy Overview
            item {
                val cs = snap.cloudSummary
                ThemedCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, tint = Emerald500, modifier = Modifier.size(20.dp))
                        Text(
                            text = "Privacy & Encryption Boundary",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        KpiMetricTile("Local-Only", "${cs.localOnlyCount}", Emerald500, Modifier.weight(1f))
                        KpiMetricTile("Cloud-Eligible", "${cs.cloudEligibleCount}", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                        KpiMetricTile("D1 Archived", "${cs.archivedMemoriesCount}", MaterialTheme.colorScheme.secondary, Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Your private information never leaves this device. Only approved non-sensitive memories become eligible for encrypted cloud archival after the selected retention period.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusBadge(
                            text = "AES-256-GCM + SQLCipher",
                            container = Emerald500.copy(alpha = 0.12f),
                            content = Emerald500
                        )
                        StatusBadge(
                            text = if (cs.isCloudObservabilityEnabled) "Telemetry: Zero-PII Cloud Opt-In" else "Telemetry: Local-Only Default",
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // 4. Performance Overview
            item {
                ThemedCard {
                    Text(
                        text = "Performance Overview (${snap.windowLabel})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    if (!snap.hasData) {
                        Text(
                            text = "No operations recorded in the last ${snap.windowLabel}. Perform a voice query, memory search, save, or sync to populate real metrics.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            KpiMetricTile("Total Ops", "${snap.totalCount}", MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                            KpiMetricTile(
                                "Success Rate",
                                String.format(Locale.US, "%.1f%%", snap.successRatePercent),
                                Emerald500,
                                Modifier.weight(1f)
                            )
                            KpiMetricTile(
                                "Error Rate",
                                String.format(Locale.US, "%.1f%%", snap.errorRatePercent),
                                if (snap.failedCount > 0) Rose500 else Emerald500,
                                Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            KpiMetricTile(
                                "Avg Latency",
                                snap.avgLatencyMs?.let { String.format(Locale.US, "%.0f ms", it) } ?: "—",
                                MaterialTheme.colorScheme.primary,
                                Modifier.weight(1f)
                            )
                            KpiMetricTile(
                                "P95 Latency",
                                snap.p95LatencyMs?.let { "$it ms" } ?: "—",
                                MaterialTheme.colorScheme.secondary,
                                Modifier.weight(1f)
                            )
                            KpiMetricTile(
                                "HTTP RPM",
                                "${snap.httpRequestsPerMinute}",
                                MaterialTheme.colorScheme.primary,
                                Modifier.weight(1f)
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Local ops: ${snap.localOpsCount} · Cloud HTTP ops: ${snap.httpTotalCount} (${snap.httpSuccessCount} ok / ${snap.httpFailedCount} err) · Queued telemetry: ${snap.pendingUploadCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 5. Analytics Charts (Lightweight Compose Canvas)
            if (snap.timelineBuckets.isNotEmpty()) {
                item {
                    ThemedCard {
                        Text(
                            text = "Analytics Trends",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Operations Over Time · Local vs Cloud",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        DualSeriesBarChart(
                            buckets = snap.timelineBuckets,
                            valueA = { it.localOps },
                            valueB = { it.cloudOps },
                            colorA = MaterialTheme.colorScheme.primary,
                            colorB = MaterialTheme.colorScheme.secondary,
                            labelA = "Local",
                            labelB = "Cloud"
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Outcomes & Sync Activity · Success vs Errors",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        DualSeriesBarChart(
                            buckets = snap.timelineBuckets,
                            valueA = { it.successOps },
                            valueB = { it.failedOps },
                            colorA = Emerald500,
                            colorB = Rose500,
                            labelA = "Success",
                            labelB = "Failed"
                        )
                    }
                }
            }

            // 6. Operations Breakdown
            if (snap.breakdown.isNotEmpty()) {
                item {
                    Text(
                        text = "Operations Breakdown (${snap.breakdown.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(snap.breakdown, key = { "${it.operationName}_${it.eventType}" }) { row ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = row.operationName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                StatusBadge(
                                    text = if (row.eventType == TelemetryEventType.HTTP_REQUEST) "CLOUD HTTP" else "LOCAL",
                                    container = if (row.eventType == TelemetryEventType.HTTP_REQUEST) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    content = if (row.eventType == TelemetryEventType.HTTP_REQUEST) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${row.successCount}/${row.totalCount} OK",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (row.failedCount > 0) Rose500 else Emerald500
                                )
                                Text(
                                    text = String.format(Locale.US, "%.0f ms avg", row.avgLatencyMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // 7. Recent Activity Logs with Category Filters
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Recent Activity (${filteredLogs.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ActivityLogFilter.entries.forEach { f ->
                            FilterChip(
                                selected = logFilter == f,
                                onClick = { logFilter = f },
                                label = { Text(f.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }
            }

            if (filteredLogs.isEmpty()) {
                item {
                    ThemedCard {
                        Text(
                            text = "No matching events for \"${logFilter.label}\" in this window.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(filteredLogs.take(30), key = { it.eventId }) { ev ->
                    ActivityLogRow(ev)
                }
            }

            // 8. Expandable Advanced Diagnostics (masked by default)
            item {
                ThemedCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { diagnosticsExpanded = !diagnosticsExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                text = "Advanced Diagnostics",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Icon(
                            imageVector = if (diagnosticsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Toggle diagnostics"
                        )
                    }
                    AnimatedVisibility(visible = diagnosticsExpanded) {
                        Column(
                            modifier = Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DiagnosticKvRow("Anonymous Device ID", maskId(snap.deviceId))
                            DiagnosticKvRow("Session ID", maskId(snap.sessionId))
                            DiagnosticKvRow("Worker Host", snap.workerHostLabel)
                            DiagnosticKvRow("D1 Health Probe", if (snap.d1Connected) "Connected (${snap.workerHealthLatencyMs ?: 0} ms)" else "Not verified / offline")
                            DiagnosticKvRow("Telemetry Queue", "${snap.pendingUploadCount} pending event(s)")
                            DiagnosticKvRow(
                                "Last Telemetry Flush",
                                snap.lastFlushAtMs?.let {
                                    SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()).format(Date(it)) +
                                        if (snap.lastFlushSucceeded == true) " (OK)" else " (Retry queued)"
                                } ?: "Not flushed yet"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemedCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

@Composable
private fun CloudConnectivityBanner(
    state: CloudConnectivityState,
    d1Connected: Boolean,
    latencyMs: Long?,
    detail: String,
    onVerifyClick: () -> Unit
) {
    val (label, tint) = when (state) {
        CloudConnectivityState.OFFLINE_BUILD -> "Offline Build (Zero Network)" to MaterialTheme.colorScheme.onSurfaceVariant
        CloudConnectivityState.OFFLINE -> "Device Offline" to MaterialTheme.colorScheme.onSurfaceVariant
        CloudConnectivityState.INTERNET_AVAILABLE -> "Internet Ready · Cloud Unchecked" to Amber500
        CloudConnectivityState.CHECKING_CLOUD -> "Checking Worker & D1…" to MaterialTheme.colorScheme.primary
        CloudConnectivityState.CLOUD_CONNECTED ->
            "Cloud Connected · D1 Ready" + (latencyMs?.let { " (${it}ms)" } ?: "") to Emerald500
        CloudConnectivityState.CLOUD_UNAVAILABLE ->
            "Cloud Temporarily Unavailable" + (if (!d1Connected && detail.isNotBlank()) " · $detail" else "") to Rose500
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = tint.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(tint, CircleShape)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = tint,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state != CloudConnectivityState.OFFLINE_BUILD) {
                TextButton(onClick = onVerifyClick, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                    Text("Verify", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun DualSeriesBarChart(
    buckets: List<TelemetryBucketPoint>,
    valueA: (TelemetryBucketPoint) -> Int,
    valueB: (TelemetryBucketPoint) -> Int,
    colorA: Color,
    colorB: Color,
    labelA: String,
    labelB: String
) {
    val maxVal = remember(buckets) {
        buckets.maxOfOrNull { maxOf(valueA(it), valueB(it)) }?.coerceAtLeast(1) ?: 1
    }
    val baselineColor = MaterialTheme.colorScheme.outlineVariant

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp)
        ) {
            val w = size.width
            val h = size.height
            drawLine(
                color = baselineColor,
                start = Offset(0f, h - 2f),
                end = Offset(w, h - 2f),
                strokeWidth = 2f
            )
            val count = buckets.size.coerceAtLeast(1)
            val groupW = w / count
            val barW = (groupW * 0.30f).coerceIn(6f, 22f)
            val gap = 4f
            buckets.forEachIndexed { idx, pt ->
                val cx = idx * groupW + groupW / 2f
                val hA = (valueA(pt).toFloat() / maxVal.toFloat()) * (h - 10f)
                val hB = (valueB(pt).toFloat() / maxVal.toFloat()) * (h - 10f)
                if (hA > 0f) {
                    drawRoundRect(
                        color = colorA,
                        topLeft = Offset(cx - barW - gap / 2f, h - 2f - hA),
                        size = Size(barW, hA),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
                if (hB > 0f) {
                    drawRoundRect(
                        color = colorB,
                        topLeft = Offset(cx + gap / 2f, h - 2f - hB),
                        size = Size(barW, hB),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                LegendDot(labelA, colorA)
                LegendDot(labelB, colorB)
            }
            Text("Peak: $maxVal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ActivityLogRow(ev: TelemetryEventRecord) {
    val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ev.completedAt))
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = ev.operationName,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "$ts · ${ev.durationMs} ms · ${if (ev.eventType == TelemetryEventType.HTTP_REQUEST) "Cloud" else "Local"}" +
                        (if (ev.errorCategory != "NONE") " · ${ev.errorCategory}" else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ev.success) MaterialTheme.colorScheme.onSurfaceVariant else Rose500
                )
            }
            StatusBadge(
                text = if (ev.success) "OK" else "FAIL" + (ev.httpStatus?.let { " $it" } ?: ""),
                container = if (ev.success) Emerald500.copy(alpha = 0.14f) else Rose500.copy(alpha = 0.14f),
                content = if (ev.success) Emerald500 else Rose500
            )
        }
    }
}

@Composable
private fun StatusBadge(text: String, container: Color, content: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = container
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = content,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun KpiMetricTile(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

@Composable
private fun DiagnosticKvRow(key: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(key, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun formatNetworkLabel(raw: String): String = when (raw) {
    "ONLINE_WIFI" -> "Wi-Fi"
    "ONLINE_CELLULAR" -> "Cellular"
    "ONLINE_ETHERNET" -> "Ethernet"
    "ONLINE" -> "Online"
    "AIRPLANE_MODE" -> "Airplane"
    else -> "Offline"
}

private fun maskId(raw: String): String {
    if (raw.length <= 8) return "••••"
    return "${raw.take(6)}••••${raw.takeLast(4)}"
}
