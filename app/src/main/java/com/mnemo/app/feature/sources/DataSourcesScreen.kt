package com.mnemo.app.feature.sources

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mnemo.app.BuildConfig
import com.mnemo.app.ui.components.ObsidianCircleIconButton
import com.mnemo.app.ui.theme.Amber500
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.ObsidianBorder
import com.mnemo.app.ui.theme.ObsidianSurface
import com.mnemo.app.ui.theme.ObsidianSurfaceElevated
import com.mnemo.app.ui.theme.VioletHero
import com.mnemo.core.model.connector.EmailAuthState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DataSourcesScreen(
    uiState: DataSourcesUiState,
    onToggleConnector: (String, Boolean) -> Unit,
    onSyncAllNow: () -> Unit,
    onRefresh: () -> Unit,
    onClearBanner: () -> Unit,
    onNavigateBack: () -> Unit,
    onUpdateGmailClientId: (String) -> Unit = {},
    onSaveGmailClientId: () -> Unit = {},
    onBuildGmailSignInIntent: () -> Intent? = { null },
    onStartGmailSignIn: (Activity?, (IntentSender) -> Unit, (Intent) -> Unit) -> Unit = { _, _, onBrowser ->
        onBuildGmailSignInIntent()?.let(onBrowser)
    },
    onHandleNativeGmailResult: (Activity?, Intent?) -> Unit = { _, _ -> },
    onDisconnectGmail: () -> Unit = {},
    onFetchGmailMessages: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val snackbarHostState = remember { SnackbarHostState() }
    var showClientIdEditor by remember { mutableStateOf(false) }

    val runtimePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefresh()
    }

    val gmailAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefresh()
    }

    val nativeGmailLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        onHandleNativeGmailResult(activity, result.data)
    }

    LaunchedEffect(uiState.bannerMessage) {
        uiState.bannerMessage?.let {
            snackbarHostState.showSnackbar(it)
            onClearBanner()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ObsidianCircleIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        onClick = onNavigateBack
                    )
                    Button(
                        onClick = onSyncAllNow,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VioletHero, contentColor = Color.White)
                    ) {
                        androidx.compose.material3.Icon(Icons.Default.Sync, null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sync Now")
                    }
                }
            }

            item {
                Column {
                    Text(
                        text = "Data Sources\n& Connectors",
                        style = MaterialTheme.typography.displaySmall
                    )
                    Text(
                        text = "Grant access just-in-time. Disable or clear any source anytime.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LavenderPastel
                    )
                }
            }

            if (uiState.isSyncing) {
                item {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = VioletHero)
                }
            }

            // Read-Only Gmail OAuth Card (Hybrid Flavor)
            item {
                val gmail = uiState.gmailStatus
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Gmail (Read-Only)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (!uiState.isHybridFlavor) {
                                        "Offline build — network disabled cleanly"
                                    } else {
                                        "Status: ${gmail.authState.name} · ${gmail.connectedEmail ?: "No account"}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (gmail.authState == EmailAuthState.CONNECTED) Emerald500 else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = gmail.statusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (uiState.isHybridFlavor) {
                            if (gmail.hasClientIdConfigured && !showClientIdEditor) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Google OAuth Client: Configured securely",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Emerald500
                                    )
                                    androidx.compose.material3.TextButton(
                                        onClick = { showClientIdEditor = true }
                                    ) {
                                        Text("Update ID")
                                    }
                                }
                            } else {
                                OutlinedTextField(
                                    value = uiState.gmailClientIdInput,
                                    onValueChange = onUpdateGmailClientId,
                                    label = { Text("Google Cloud OAuth 2.0 Client ID") },
                                    placeholder = { Text("Paste new OAuth Client ID (hidden after save)") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!gmail.hasClientIdConfigured || showClientIdEditor) {
                                    OutlinedButton(
                                        onClick = {
                                            onSaveGmailClientId()
                                            showClientIdEditor = false
                                        }
                                    ) {
                                        Text("Save ID")
                                    }
                                }
                                if (gmail.authState == EmailAuthState.CONNECTED) {
                                    Button(
                                        onClick = onFetchGmailMessages,
                                        enabled = !uiState.isFetchingEmails,
                                        colors = ButtonDefaults.buttonColors(containerColor = VioletHero, contentColor = Color.White)
                                    ) {
                                        Text(if (uiState.isFetchingEmails) "Fetching..." else "Fetch Messages")
                                    }
                                    OutlinedButton(onClick = onDisconnectGmail) {
                                        Text("Disconnect")
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            onStartGmailSignIn(
                                                activity,
                                                { sender ->
                                                    nativeGmailLauncher.launch(
                                                        IntentSenderRequest.Builder(sender).build()
                                                    )
                                                },
                                                { browserIntent ->
                                                    gmailAuthLauncher.launch(browserIntent)
                                                }
                                            )
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = VioletHero, contentColor = Color.White)
                                    ) {
                                        Text("Sign In with Gmail")
                                    }
                                }
                            }
                            if (uiState.recentEmails.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Recent Gmail (${uiState.recentEmails.size})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Emerald500
                                )
                                uiState.recentEmails.take(4).forEach { mail ->
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = ObsidianSurfaceElevated,
                                        border = BorderStroke(1.dp, ObsidianBorder),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = mail.subject.ifBlank { "(No Subject)" },
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = mail.senderName.ifBlank { mail.senderEmail },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            if (mail.snippet.isNotBlank()) {
                                                Text(
                                                    text = mail.snippet.take(120),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val visibleConnectors = uiState.connectors.filterNot {
                it.descriptor.id == "gmail_readonly" ||
                    it.descriptor.id == "google_gmail_oauth"
            }
            items(visibleConnectors, key = { it.descriptor.id }) { status ->
                val desc = status.descriptor
                val badgeText = when {
                    !status.isConfigured -> "Not Configured"
                    status.hasPermission && status.isEnabled -> "Active · ${status.indexedCount} indexed"
                    !status.hasPermission -> "Permission Needed"
                    else -> "Disabled"
                }
                val badgeColor = when {
                    !status.isConfigured -> MaterialTheme.colorScheme.onSurfaceVariant
                    status.hasPermission && status.isEnabled -> Emerald500
                    else -> Amber500
                }

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = ObsidianSurface,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = desc.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = badgeColor
                                )
                            }
                            if (status.isConfigured) {
                                Switch(
                                    checked = status.isEnabled,
                                    onCheckedChange = { onToggleConnector(desc.id, it) },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = VioletHero
                                    )
                                )
                            }
                        }

                        if (desc.limitations.isNotBlank()) {
                            Text(
                                text = desc.limitations,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        status.lastSyncedAt?.let { ts ->
                            val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(ts))
                            Text(
                                text = "Last synced: $fmt",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (status.isConfigured && !status.hasPermission) {
                            val androidPerms = desc.requiredPermissions.filter { it.startsWith("android.permission.") }
                            if (desc.id == "notifications") {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Open Notification Access Settings")
                                }
                            } else if (desc.id == "gallery_media") {
                                OutlinedButton(
                                    onClick = {
                                        val galleryPerms = when {
                                            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                                                android.Manifest.permission.READ_MEDIA_IMAGES,
                                                android.Manifest.permission.READ_MEDIA_VIDEO,
                                                android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                                            )
                                            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU -> arrayOf(
                                                android.Manifest.permission.READ_MEDIA_IMAGES,
                                                android.Manifest.permission.READ_MEDIA_VIDEO
                                            )
                                            else -> arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                                        }
                                        runtimePermissionLauncher.launch(galleryPerms)
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Grant Gallery Access")
                                }
                            } else if (androidPerms.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        runtimePermissionLauncher.launch(androidPerms.toTypedArray())
                                    },
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text("Grant Access")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
