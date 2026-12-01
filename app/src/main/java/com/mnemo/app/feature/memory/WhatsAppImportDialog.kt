package com.mnemo.app.feature.memory

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mnemo.app.background.ingestion.WhatsAppArchiveInfo
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.ObsidianBorder
import com.mnemo.app.ui.theme.ObsidianSurfaceElevated
import com.mnemo.app.ui.theme.Rose500
import com.mnemo.app.ui.theme.VioletHero
import com.mnemo.intelligence.ingestion.WhatsAppParsePreview
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WhatsAppImportPreviewDialog(
    preview: WhatsAppParsePreview,
    onConfirmImport: () -> Unit,
    onDismiss: () -> Unit
) {
    val dateFmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
    val rangeStr = if (preview.earliestTimestampMs != null && preview.latestTimestampMs != null) {
        "${dateFmt.format(Date(preview.earliestTimestampMs!!))} – ${dateFmt.format(Date(preview.latestTimestampMs!!))}"
    } else {
        "Unknown dates"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Import WhatsApp Chat",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = ObsidianSurfaceElevated,
                    border = BorderStroke(1.dp, ObsidianBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = preview.chatName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = LavenderPastel
                        )
                        Text(
                            text = "${preview.parsedMessages} messages parsed (${preview.skippedSystemMessages} system, ${preview.skippedMediaPlaceholders} media skipped)",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Date range: $rangeStr",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (preview.participants.isNotEmpty()) {
                            Text(
                                text = "Participants: ${preview.participants.take(5).joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Text(
                    text = "Only parsed message threads will be encrypted locally inside SQLCipher. No network upload occurs.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmImport,
                enabled = preview.parsedMessages > 0,
                colors = ButtonDefaults.buttonColors(containerColor = VioletHero, contentColor = Color.White)
            ) {
                Text("Encrypt & Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun ManageWhatsAppArchivesDialog(
    archives: List<WhatsAppArchiveInfo>,
    onDeleteArchive: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Imported Chat Archives", fontWeight = FontWeight.Bold) },
        text = {
            if (archives.isEmpty()) {
                Text(
                    text = "No WhatsApp chat archives have been imported yet. Use 'Import Chat' or Share a .txt export directly to Mnemo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    archives.forEach { archive ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = ObsidianSurfaceElevated,
                            border = BorderStroke(1.dp, ObsidianBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(archive.chatName, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "${archive.chunkCount} thread chunks · ${archive.participants.take(3).joinToString(", ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onDeleteArchive(archive.archiveId) },
                                    border = BorderStroke(1.dp, Rose500.copy(alpha = 0.5f))
                                ) {
                                    Text("Delete", color = Rose500)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
