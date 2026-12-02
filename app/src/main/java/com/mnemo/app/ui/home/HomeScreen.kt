package com.mnemo.app.ui.home

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mnemo.app.feature.memory.MemoryCard
import com.mnemo.app.feature.voice.provider.VoiceMode
import com.mnemo.app.ui.components.MnemoReactiveWaveform
import com.mnemo.app.ui.components.ObsidianCircleIconButton
import com.mnemo.app.ui.components.ObsidianFacetLogo
import com.mnemo.app.ui.components.ObsidianPillFilterChip
import com.mnemo.app.ui.components.OnlineOfflineMaterialSwitch
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.LavenderSoft
import com.mnemo.app.ui.theme.LilacCoreViolet
import com.mnemo.app.ui.theme.LilacDeepPurple
import com.mnemo.app.ui.theme.LilacOrchid
import com.mnemo.app.ui.theme.LilacPinkGlow
import com.mnemo.app.ui.theme.MnemoBlueDeep
import com.mnemo.app.ui.theme.MnemoBluePrimary
import com.mnemo.app.ui.theme.MnemoBorderLight
import com.mnemo.app.ui.theme.MnemoSurfaceLight
import com.mnemo.app.ui.theme.MnemoTextPrimaryLight
import com.mnemo.app.ui.theme.MnemoTextSecondaryLight
import com.mnemo.app.ui.theme.ObsidianBorder
import com.mnemo.app.ui.theme.ObsidianCanvas
import com.mnemo.app.ui.theme.ObsidianSurface
import com.mnemo.app.ui.theme.ObsidianSurfaceElevated
import com.mnemo.app.ui.theme.VioletDeep
import com.mnemo.app.ui.theme.VioletGlow
import com.mnemo.app.ui.theme.VioletHero
import com.mnemo.app.ui.theme.VioletPrimary
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.ReminderItem
import com.mnemo.core.model.ReminderStatus
import java.util.Calendar

@Composable
fun HomeScreen(
    uiState: HomeUiState,
    onNavigateToChat: () -> Unit,
    onNavigateToMemories: () -> Unit,
    onNavigateToDiagnostics: () -> Unit,
    onNavigateToVoiceTest: () -> Unit = {},
    onNavigateToActivity: () -> Unit = {},
    onNavigateToDataSources: () -> Unit = {},
    onNavigateToPrivacy: () -> Unit = {},
    onNavigateToSettings: () -> Unit = {},
    onNavigateToVoiceSettings: () -> Unit = {},
    onNavigateToPrivateVault: () -> Unit = onNavigateToMemories,
    onNavigateToProfile: () -> Unit = {},
    onToggleOnlineMode: (Boolean) -> Unit = {},
    onClearStatusNotice: () -> Unit = {},
    onSelectFilter: (DataSourceType?) -> Unit = {},
    onToggleReminder: (ReminderItem) -> Unit = {},
    onDeleteRecentMemory: (String) -> Unit = {},
    onToggleFloatingBubble: (Boolean) -> Unit = {},
    onRequestOverlayPermission: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {}
) {
    val baseGreeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..21 -> "Good evening"
        else -> "Late night focus"
    }
    val greeting = if (uiState.userNickname.isNotBlank()) {
        "$baseGreeting, ${uiState.userNickname}"
    } else {
        baseGreeting
    }

    val modeLabel = when {
        uiState.isOnlineSwitchActive && uiState.voiceMode == VoiceMode.CONVERSATIONAL_AGENT -> "Online · ElevenLabs Live"
        uiState.isOnlineSwitchActive -> "Online · ElevenLabs Ready"
        else -> "Offline · On-Device"
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.statusNotice) {
        uiState.statusNotice?.let {
            snackbarHostState.showSnackbar(it)
            onClearStatusNotice()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { scaffoldPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(scaffoldPadding),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Top Profile, Online/Offline Material Switch & Privacy Quick Action
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = ObsidianSurfaceElevated,
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier
                                .size(42.dp)
                                .clickable { onNavigateToProfile() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                ObsidianFacetLogo(size = 24.dp)
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Mnemo",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = Emerald500,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "$greeting · $modeLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OnlineOfflineMaterialSwitch(
                            isOnline = uiState.isOnlineSwitchActive,
                            onCheckedChange = onToggleOnlineMode,
                            compact = true
                        )
                        ObsidianCircleIconButton(
                            icon = Icons.Default.Shield,
                            contentDescription = "Privacy & Encryption",
                            onClick = onNavigateToPrivacy
                        )
                    }
                }
            }

            // 2. Editorial Hero Display Title (matches reference bold 2-line display typography)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Your Personal\nMemory",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    // Quick Ask Mnemo search bar
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigateToChat() },
                        shape = RoundedCornerShape(999.dp),
                        color = ObsidianSurface,
                        border = BorderStroke(1.dp, ObsidianBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Ask Mnemo about contacts, calls, files...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = VioletHero.copy(alpha = 0.2f),
                                modifier = Modifier
                                    .size(32.dp)
                                    .clickable { onNavigateToVoiceTest() }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = "Voice Studio",
                                        tint = LavenderPastel,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Outlined Filter Pill Strip (All [count], Messages, Files, Calendar, Contacts)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ObsidianPillFilterChip(
                        label = "All",
                        count = uiState.totalMemoriesCount,
                        selected = uiState.selectedFilter == null,
                        onClick = { onSelectFilter(null) }
                    )
                    ObsidianPillFilterChip(
                        label = "Messages",
                        selected = uiState.selectedFilter == DataSourceType.MESSAGE,
                        onClick = { onSelectFilter(DataSourceType.MESSAGE) }
                    )
                    ObsidianPillFilterChip(
                        label = "Files",
                        selected = uiState.selectedFilter == DataSourceType.FILE,
                        onClick = { onSelectFilter(DataSourceType.FILE) }
                    )
                    ObsidianPillFilterChip(
                        label = "Calendar",
                        selected = uiState.selectedFilter == DataSourceType.CALENDAR,
                        onClick = { onSelectFilter(DataSourceType.CALENDAR) }
                    )
                    ObsidianPillFilterChip(
                        label = "Contacts",
                        selected = uiState.selectedFilter == DataSourceType.CONTACT,
                        onClick = { onSelectFilter(DataSourceType.CONTACT) }
                    )
                }
            }

            // 4. Dual Bento Cards (Violet Checklist Card + Schedule / Daily Brief Card)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Left Hero Blue Card: Commitments & Reminders Checklist
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(216.dp)
                            .clickable { onNavigateToActivity() },
                        shape = RoundedCornerShape(28.dp),
                        color = Color.Transparent
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(MnemoBluePrimary, MnemoBlueDeep)
                                    )
                                )
                                .padding(16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "Tasks &\nReminders",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = Color.White.copy(alpha = 0.22f),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.FavoriteBorder,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                val displayed = uiState.reminders.take(3)
                                if (displayed.isEmpty()) {
                                    BentoChecklistPill(
                                        label = "Add reminder",
                                        checked = false,
                                        onClick = onNavigateToActivity
                                    )
                                    BentoChecklistPill(
                                        label = "Import chat",
                                        checked = false,
                                        onClick = onNavigateToMemories
                                    )
                                } else {
                                    displayed.forEach { reminder ->
                                        BentoChecklistPill(
                                            label = reminder.title,
                                            checked = reminder.status == ReminderStatus.COMPLETED,
                                            onClick = { onToggleReminder(reminder) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Right Hero Violet-Indigo Card: Today's Brief & Schedule
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(216.dp)
                            .clickable { onNavigateToActivity() },
                        shape = RoundedCornerShape(28.dp),
                        color = Color.Transparent
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(LilacCoreViolet, LilacOrchid, LilacPinkGlow.copy(alpha = 0.85f))
                                    )
                                )
                                .padding(16.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column {
                                    Text(
                                        text = "Today's\nDaily Brief",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (uiState.todayEvents.isEmpty()) {
                                            "${uiState.proposedCommitmentsCount} proposed"
                                        } else {
                                            "${uiState.todayEvents.size} events today"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.85f)
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = Color.White.copy(alpha = 0.22f),
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.CalendarMonth,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color.White.copy(alpha = 0.22f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    val highlight = uiState.todayEvents.firstOrNull()?.title
                                        ?: "Daily briefing ready"
                                    Text(
                                        text = highlight,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Open Activity Hub →",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.9f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 5. Full-width Light Dual-Memory & Data Sources Bento Card
            item {
                val activeConnectors = uiState.connectorStatuses.count { it.isEnabled && it.hasPermission }
                val totalLocalConnectors = uiState.connectorStatuses.count { !it.descriptor.isOnline }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateToDataSources() },
                    shape = RoundedCornerShape(28.dp),
                    color = MnemoSurfaceLight,
                    border = BorderStroke(1.dp, MnemoBorderLight),
                    shadowElevation = 2.dp
                ) {
                    Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(46.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = LilacCoreViolet,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(14.dp))
                                Column {
                                    Text(
                                        text = "${uiState.totalMemoriesCount} General · ${uiState.privateVaultCount} Vault ${if (uiState.isVaultLocked) "(Locked)" else "(Unlocked)"}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MnemoTextSecondaryLight
                                    )
                                    Text(
                                        text = "Data Sources ($activeConnectors/$totalLocalConnectors active)",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MnemoTextPrimaryLight
                                    )
                                }
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Manage Data Sources",
                                        tint = MnemoBluePrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onNavigateToPrivateVault,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("View Private Vault", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onNavigateToDataSources,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Connectors", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // 5b. Live Reactive Mnemo Voice Waveform Strip
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MnemoSurfaceLight,
                    border = BorderStroke(1.dp, MnemoBorderLight),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateToChat() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(0.95f)) {
                            Text(
                                text = "Mnemo Voice",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MnemoTextPrimaryLight
                            )
                            Text(
                                text = "$modeLabel · Tap to ask",
                                style = MaterialTheme.typography.labelSmall,
                                color = MnemoTextSecondaryLight
                            )
                        }
                        MnemoReactiveWaveform(
                            voiceState = uiState.voiceState,
                            amplitude = uiState.audioLevel,
                            height = 42.dp,
                            modifier = Modifier.weight(1.3f)
                        )
                    }
                }
            }

            // 6. Floating Bubble Quick Control Card (Clean Obsidian Bento)
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = VioletHero.copy(alpha = 0.2f),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = VioletGlow,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Floating Mnemo Overlay",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (uiState.hasOverlayPermission) {
                                        if (uiState.isFloatingBubbleActive) "Overlay active over apps" else "Ready to summon anywhere"
                                    } else {
                                        "Tap switch to grant overlay access"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = uiState.isFloatingBubbleActive,
                            onCheckedChange = { enabled ->
                                if (enabled && !uiState.hasOverlayPermission) {
                                    onRequestOverlayPermission()
                                } else {
                                    onToggleFloatingBubble(enabled)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = VioletHero
                            )
                        )
                    }
                }
            }

            // 7. Recent Memories Preview Section
            if (uiState.recentMemories.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recent Memories",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "View All →",
                            style = MaterialTheme.typography.labelMedium,
                            color = LavenderPastel,
                            modifier = Modifier.clickable { onNavigateToMemories() }
                        )
                    }
                }
                items(uiState.recentMemories, key = { it.id }) { item ->
                    MemoryCard(
                        item = item,
                        onDeleteClick = onDeleteRecentMemory
                    )
                }
            }
        }
    }
}

@Composable
private fun BentoChecklistPill(
    label: String,
    checked: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = Color.White.copy(alpha = 0.20f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (checked) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
