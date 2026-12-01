package com.mnemo.app.feature.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mnemo.app.ui.components.ObsidianCircleIconButton
import com.mnemo.app.ui.components.ObsidianQuoteCallout
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.ObsidianBorder
import com.mnemo.app.ui.theme.ObsidianSurface
import com.mnemo.app.ui.theme.ObsidianSurfaceElevated
import com.mnemo.app.ui.theme.VioletHero
import com.mnemo.core.model.ReminderItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ActivityScreen(
    uiState: ActivityUiState,
    onRefreshBrief: () -> Unit,
    onCreateReminder: (title: String, notes: String, dueInHours: Long?) -> Unit,
    onApproveCommitment: (ReminderItem) -> Unit,
    onDismissCommitment: (String) -> Unit,
    onCompleteReminder: (String) -> Unit,
    onSnoozeReminder: (ReminderItem) -> Unit,
    onDeleteReminder: (String) -> Unit,
    onClearBanner: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.statusBanner) {
        uiState.statusBanner?.let {
            snackbarHostState.showSnackbar(it)
            onClearBanner()
        }
    }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("New Reminder") },
                containerColor = VioletHero,
                contentColor = Color.White,
                shape = RoundedCornerShape(999.dp)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column {
                        Text(
                            text = "Activity &\nDaily Brief",
                            style = MaterialTheme.typography.displaySmall
                        )
                        Text(
                            text = "Schedule, reminders, and local commitments",
                            style = MaterialTheme.typography.labelSmall,
                            color = LavenderPastel
                        )
                    }
                    ObsidianCircleIconButton(
                        icon = Icons.Default.Refresh,
                        contentDescription = "Refresh Daily Brief",
                        onClick = onRefreshBrief
                    )
                }
            }

            if (uiState.isRefreshing) {
                item {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = VioletHero
                    )
                }
            }

            // Editorial Quote Brief Card (Reference Right-Screen Quote Block)
            item {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Today's Summary",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        ObsidianQuoteCallout(
                            text = uiState.brief?.formattedSummary
                                ?: "Tap refresh to compile today's calendar, active reminders, and commitments.",
                            sourceLabel = "Synthesized locally · Zero network upload"
                        )
                    }
                }
            }

            // Proposed Commitments Awaiting Approval
            if (uiState.proposedCommitments.isNotEmpty()) {
                item {
                    Text(
                        text = "Suggested Commitments (${uiState.proposedCommitments.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = LavenderPastel
                    )
                }
                items(uiState.proposedCommitments, key = { it.id }) { proposal ->
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = ObsidianSurfaceElevated,
                        border = BorderStroke(1.dp, VioletHero.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = proposal.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (proposal.notes.isNotBlank()) {
                                Text(
                                    text = proposal.notes,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onApproveCommitment(proposal) },
                                    colors = ButtonDefaults.buttonColors(containerColor = VioletHero, contentColor = Color.White),
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Approve")
                                }
                                OutlinedButton(
                                    onClick = { onDismissCommitment(proposal.id) },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Icon(Icons.Default.Close, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Dismiss")
                                }
                            }
                        }
                    }
                }
            }

            // Active Reminders
            item {
                Text(
                    text = "Active Reminders (${uiState.activeReminders.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            if (uiState.activeReminders.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No active reminders. Tap 'New Reminder' or approve a suggested commitment.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(uiState.activeReminders, key = { it.id }) { rem ->
                    val dueStr = rem.dueAt?.let {
                        SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()).format(Date(it))
                    } ?: "No due date"
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rem.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = dueStr,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = LavenderPastel
                                )
                            }
                            IconButton(onClick = { onCompleteReminder(rem.id) }) {
                                Icon(Icons.Default.Check, "Complete", tint = Emerald500)
                            }
                            IconButton(onClick = { onSnoozeReminder(rem) }) {
                                Icon(Icons.Default.Snooze, "Snooze 30m", tint = LavenderPastel)
                            }
                            IconButton(onClick = { onDeleteReminder(rem.id) }) {
                                Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Today's Calendar Events
            if (uiState.todayEvents.isNotEmpty()) {
                item {
                    Text(
                        text = "Today's Calendar (${uiState.todayEvents.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(uiState.todayEvents, key = { it.id }) { ev ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.CalendarMonth, null, tint = Emerald500)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(ev.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = ev.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Recent Notifications
            if (uiState.recentNotifications.isNotEmpty()) {
                item {
                    Text(
                        text = "Recent Captured Notifications (${uiState.recentNotifications.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(uiState.recentNotifications.take(5), key = { it.id }) { notif ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.NotificationsNone, null, tint = LavenderPastel)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(notif.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = notif.content.take(140),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        var selectedHours by remember { mutableStateOf<Long?>(2L) }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Encrypted Reminder", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Reminder title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1L to "1h", 3L to "3h", 24L to "Tomorrow").forEach { (hrs, label) ->
                            FilterChip(
                                selected = selectedHours == hrs,
                                onClick = { selectedHours = hrs },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateReminder(title, notes, selectedHours)
                        showCreateDialog = false
                    },
                    enabled = title.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = VioletHero, contentColor = Color.White)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }
}
