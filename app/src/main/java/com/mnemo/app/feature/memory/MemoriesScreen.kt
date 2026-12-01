package com.mnemo.app.feature.memory

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.vault.PrivateVaultRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mnemo.app.ui.components.ObsidianPillFilterChip
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.ObsidianBorder
import com.mnemo.app.ui.theme.ObsidianSurface
import com.mnemo.app.ui.theme.VioletHero
import com.mnemo.app.ui.theme.VioletPrimary
import com.mnemo.core.model.DataSourceType

@Composable
fun MemoriesScreen(
    uiState: MemoriesUiState,
    onSearchQueryChanged: (String) -> Unit,
    onSourceFilterSelected: (DataSourceType?) -> Unit = {},
    onAddMemory: (title: String, content: String, sourceType: DataSourceType, approveForFutureCloud: Boolean) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onSelectVaultTab: (MemoryVaultTab) -> Unit = {},
    onUnlockPrivateVault: (FragmentActivity?) -> Unit = {},
    onLockPrivateVault: () -> Unit = {},
    onDeletePrivateVaultRecord: (String) -> Unit = {},
    onToggleCloudApproval: (MemoryItem, Boolean) -> Unit = { _, _ -> },
    onSeedDemoData: () -> Unit,
    onImportDocumentUri: (Uri) -> Unit = {},
    onImportFolderUri: (Uri) -> Unit = {},
    onPreviewWhatsAppUri: (Uri) -> Unit = {},
    onConfirmWhatsAppImport: () -> Unit = {},
    onDismissWhatsAppPreview: () -> Unit = {},
    onDeleteWhatsAppArchive: (String) -> Unit = {},
    onClearNotification: () -> Unit
) {
    val activity = LocalContext.current as? FragmentActivity
    var showAddDialog by remember { mutableStateOf(false) }
    var showArchivesDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportDocumentUri(uri)
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) onImportFolderUri(uri)
    }

    val whatsAppPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onPreviewWhatsAppUri(uri)
    }

    LaunchedEffect(uiState.userNotification) {
        uiState.userNotification?.let {
            snackbarHostState.showSnackbar(it)
            onClearNotification()
        }
    }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddDialog = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add Note") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                shape = RoundedCornerShape(999.dp)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 18.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column {
                    Text(
                        text = "Dual\nMemory",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${uiState.totalCount} General · ${uiState.privateVaultCount} Vault (SQLCipher AES-256)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Memory options")
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Manage Chat Archives (${uiState.importedArchives.size})") },
                            leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                            onClick = {
                                showMenu = false
                                showArchivesDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Load Sample Demo Data") },
                            leadingIcon = { Icon(Icons.Default.Psychology, null) },
                            onClick = {
                                showMenu = false
                                onSeedDemoData()
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Search Bar
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChanged,
                placeholder = { Text("Search memories & PDFs...", maxLines = 1) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotBlank()) {
                        IconButton(onClick = { onSearchQueryChanged("") }) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Clear",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(999.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = VioletPrimary,
                    unfocusedBorderColor = ObsidianBorder,
                    focusedContainerColor = ObsidianSurface,
                    unfocusedContainerColor = ObsidianSurface
                ),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Dual-Memory Segmented Selector: Temporary General Memory vs Private Memory Vault
            TabRow(
                selectedTabIndex = if (uiState.activeTab == MemoryVaultTab.GENERAL_TEMPORARY) 0 else 1,
                containerColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Tab(
                    selected = uiState.activeTab == MemoryVaultTab.GENERAL_TEMPORARY,
                    onClick = { onSelectVaultTab(MemoryVaultTab.GENERAL_TEMPORARY) },
                    text = { Text("General (${uiState.totalCount})") }
                )
                Tab(
                    selected = uiState.activeTab == MemoryVaultTab.PRIVATE_VAULT,
                    onClick = { onSelectVaultTab(MemoryVaultTab.PRIVATE_VAULT) },
                    text = {
                        Text(
                            text = if (uiState.isVaultLocked) {
                                "Private Vault 🔒 (${uiState.privateVaultCount})"
                            } else {
                                "Private Vault (${uiState.privateVaultCount})"
                            }
                        )
                    }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (uiState.activeTab == MemoryVaultTab.GENERAL_TEMPORARY) {
                // Outlined Filter Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ObsidianPillFilterChip(
                        label = "All",
                        count = uiState.totalCount,
                        selected = uiState.selectedSourceFilter == null,
                        onClick = { onSourceFilterSelected(null) }
                    )
                    ObsidianPillFilterChip(
                        label = "Messages",
                        selected = uiState.selectedSourceFilter == DataSourceType.MESSAGE,
                        onClick = { onSourceFilterSelected(DataSourceType.MESSAGE) }
                    )
                    ObsidianPillFilterChip(
                        label = "Files",
                        selected = uiState.selectedSourceFilter == DataSourceType.FILE,
                        onClick = { onSourceFilterSelected(DataSourceType.FILE) }
                    )
                    ObsidianPillFilterChip(
                        label = "Contacts",
                        selected = uiState.selectedSourceFilter == DataSourceType.CONTACT,
                        onClick = { onSourceFilterSelected(DataSourceType.CONTACT) }
                    )
                    ObsidianPillFilterChip(
                        label = "Calendar",
                        selected = uiState.selectedSourceFilter == DataSourceType.CALENDAR,
                        onClick = { onSourceFilterSelected(DataSourceType.CALENDAR) }
                    )
                    ObsidianPillFilterChip(
                        label = "Calls",
                        selected = uiState.selectedSourceFilter == DataSourceType.CALL_LOG,
                        onClick = { onSourceFilterSelected(DataSourceType.CALL_LOG) }
                    )
                    ObsidianPillFilterChip(
                        label = "Photos",
                        selected = uiState.selectedSourceFilter == DataSourceType.PHOTO_ALBUM,
                        onClick = { onSourceFilterSelected(DataSourceType.PHOTO_ALBUM) }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // SAF & WhatsApp Ingestion Action Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IngestionActionPill(
                        icon = Icons.Default.UploadFile,
                        label = "Import PDF / Doc",
                        onClick = {
                            docPicker.launch(
                                arrayOf(
                                    "application/pdf",
                                    "text/plain",
                                    "text/markdown",
                                    "text/csv",
                                    "application/json"
                                )
                            )
                        }
                    )
                    IngestionActionPill(
                        icon = Icons.Default.CreateNewFolder,
                        label = "Index Folder",
                        onClick = { folderPicker.launch(null) }
                    )
                    IngestionActionPill(
                        icon = Icons.Default.Chat,
                        label = "Import WhatsApp .txt",
                        onClick = { whatsAppPicker.launch(arrayOf("text/plain", "text/*")) }
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (uiState.isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(32.dp),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (uiState.memories.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Psychology,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = if (uiState.searchQuery.isBlank()) "No temporary memories yet" else "No matches found",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Add a note, import a PDF/TXT document, or import an exported WhatsApp chat.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(uiState.memories, key = { it.id }) { item ->
                            MemoryCard(
                                item = item,
                                onDeleteClick = onDeleteMemory,
                                onToggleCloudApproval = onToggleCloudApproval
                            )
                        }
                    }
                }
            } else {
                // PRIVATE MEMORY VAULT TAB (Always On-Device, Never Synced)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Always on-device · Never uploaded",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (!uiState.isVaultLocked) {
                        OutlinedButton(onClick = onLockPrivateVault) {
                            Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Lock Vault")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (uiState.isVaultLocked) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Private Memory Vault is Locked",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Confidential notes, financial records, and sensitive data are stored in an independent SQLCipher AES-256 vault encrypted by Android Keystore.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(onClick = { onUnlockPrivateVault(activity) }) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Unlock Private Vault")
                            }
                        }
                    }
                } else if (uiState.privateVaultRecords.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LockOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                            Text("Private Vault is Empty", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Confidential items detected by Mnemo Privacy Shield are automatically routed here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(top = 4.dp, bottom = 92.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(uiState.privateVaultRecords, key = { it.id }) { rec ->
                            PrivateVaultRecordCard(
                                record = rec,
                                onDelete = onDeletePrivateVaultRecord
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddMemoryDialog(
            onDismissRequest = { showAddDialog = false },
            onConfirm = { title, content, sourceType, approveCloud ->
                onAddMemory(title, content, sourceType, approveCloud)
                showAddDialog = false
            }
        )
    }

    uiState.pendingWhatsAppPreview?.let { preview ->
        WhatsAppImportPreviewDialog(
            preview = preview,
            onConfirmImport = onConfirmWhatsAppImport,
            onDismiss = onDismissWhatsAppPreview
        )
    }

    if (showArchivesDialog) {
        ManageWhatsAppArchivesDialog(
            archives = uiState.importedArchives,
            onDeleteArchive = onDeleteWhatsAppArchive,
            onDismiss = { showArchivesDialog = false }
        )
    }
}

@Composable
private fun IngestionActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFFEEF2FF),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun PrivateVaultRecordCard(
    record: PrivateVaultRecord,
    onDelete: (String) -> Unit
) {
    val dateLabel = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(record.createdAt))
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "${record.sourceType.name} · ${record.sensitivityLevel.name}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(onClick = { onDelete(record.id) }) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete Vault Record",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = record.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = record.content,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Local Only · Never Synced · $dateLabel",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
