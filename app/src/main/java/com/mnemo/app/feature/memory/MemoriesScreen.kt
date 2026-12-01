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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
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
    onAddMemory: (title: String, content: String, sourceType: DataSourceType) -> Unit,
    onDeleteMemory: (String) -> Unit,
    onSeedDemoData: () -> Unit,
    onImportDocumentUri: (Uri) -> Unit = {},
    onImportFolderUri: (Uri) -> Unit = {},
    onPreviewWhatsAppUri: (Uri) -> Unit = {},
    onConfirmWhatsAppImport: () -> Unit = {},
    onDismissWhatsAppPreview: () -> Unit = {},
    onDeleteWhatsAppArchive: (String) -> Unit = {},
    onClearNotification: () -> Unit
) {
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
                containerColor = VioletHero,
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

            // Editorial Display Header (Reference "Minhas Notas" aesthetic)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column {
                    Text(
                        text = "Encrypted\nMemories",
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${uiState.totalCount} items secured with SQLCipher AES-256",
                        style = MaterialTheme.typography.labelSmall,
                        color = LavenderPastel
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

            Spacer(modifier = Modifier.height(12.dp))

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
                        color = VioletPrimary
                    )
                }
            } else if (uiState.memories.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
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
                            tint = LavenderPastel,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = if (uiState.searchQuery.isBlank()) "Your vault is empty" else "No matches found",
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
                            onDeleteClick = onDeleteMemory
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddMemoryDialog(
            onDismissRequest = { showAddDialog = false },
            onConfirm = { title, content, sourceType ->
                onAddMemory(title, content, sourceType)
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
        color = VioletHero.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, VioletPrimary.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LavenderPastel,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = LavenderPastel
            )
        }
    }
}
