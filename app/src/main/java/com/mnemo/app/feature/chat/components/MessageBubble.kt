package com.mnemo.app.feature.chat.components

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.util.Size
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assistant
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mnemo.app.feature.chat.ChatMessage
import com.mnemo.app.feature.chat.MessageSender
import com.mnemo.app.ui.theme.Sky400
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MessageBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    isSpeakingThis: Boolean = false,
    onCopyClick: ((String) -> Unit)? = null,
    onSpeakClick: ((String) -> Unit)? = null,
    onStopSpeakingClick: (() -> Unit)? = null
) {
    val isUser = message.sender == MessageSender.USER
    val timeString = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestamp))

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!isUser) {
            Surface(
                shape = CircleShape,
                color = if (message.isError) MaterialTheme.colorScheme.errorContainer else Sky400.copy(alpha = 0.15f),
                modifier = Modifier
                    .size(28.dp)
                    .padding(bottom = 2.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (message.isError) Icons.Default.Error else Icons.Default.Assistant,
                        contentDescription = "Mnemo Assistant",
                        tint = if (message.isError) MaterialTheme.colorScheme.error else Sky400,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
        }

        Surface(
            shape = if (isUser) {
                RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)
            } else {
                RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp)
            },
            color = when {
                isUser -> MaterialTheme.colorScheme.primaryContainer
                message.isError -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.surface
            },
            border = if (!isUser && !message.isError) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f))
            } else null,
            shadowElevation = if (!isUser) 0.dp else 2.dp,
            modifier = Modifier.widthIn(max = 330.dp)
        ) {
            val contentColor = when {
                isUser -> MaterialTheme.colorScheme.onPrimaryContainer
                message.isError -> MaterialTheme.colorScheme.onErrorContainer
                else -> MaterialTheme.colorScheme.onSurface
            }

            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor
                )

                // Structured interactive result cards for contacts, emails, photos, calendar, apps & files
                if (!isUser && message.dataItems.isNotEmpty()) {
                    val cardItems = message.dataItems
                        .filter {
                            it.sourceType in setOf(
                                DataSourceType.CONTACT,
                                DataSourceType.EMAIL,
                                DataSourceType.PHOTO_ALBUM,
                                DataSourceType.CALENDAR,
                                DataSourceType.INSTALLED_APP,
                                DataSourceType.FILE
                            )
                        }
                        .take(4)
                    if (cardItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            cardItems.forEach { item ->
                                StructuredResultCard(
                                    item = item,
                                    onCopyText = onCopyClick
                                )
                            }
                        }
                    }
                }

                if (message.sources.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Sources (${message.sources.size}):",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = contentColor.copy(alpha = 0.8f)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    message.sources.forEach { source ->
                        SourceReferenceBadge(source = source)
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isUser && (onCopyClick != null || onSpeakClick != null)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (onCopyClick != null) {
                                IconButton(
                                    onClick = { onCopyClick(message.text) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Copy response",
                                        tint = contentColor.copy(alpha = 0.65f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            if (onSpeakClick != null) {
                                IconButton(
                                    onClick = {
                                        if (isSpeakingThis) onStopSpeakingClick?.invoke()
                                        else onSpeakClick(message.text)
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isSpeakingThis) Icons.Default.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = if (isSpeakingThis) "Stop speaking" else "Replay voice",
                                        tint = if (isSpeakingThis) MaterialTheme.colorScheme.error else Sky400,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    Text(
                        text = timeString,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.6f)
                    )
                }
            }
        }
    }
}

@Composable
fun LoadingBubble(
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = CircleShape,
            color = Sky400.copy(alpha = 0.15f),
            modifier = Modifier.size(28.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Assistant,
                    contentDescription = null,
                    tint = Sky400,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(6.dp))
        Surface(
            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            shadowElevation = 1.dp,
            modifier = Modifier.padding(vertical = 2.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Sky400
                )
                Text(
                    text = "Mnemo is thinking...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StructuredResultCard(
    item: MemoryItem,
    onCopyText: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    var showFullBody by remember(item.id) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            when (item.sourceType) {
                DataSourceType.CONTACT -> {
                    val phone = item.metadata["primaryPhone"]
                        ?: item.metadata["phone_number"]
                        ?: item.metadata["primary_phone"]
                        ?: item.metadata["phones"]?.split(",")?.firstOrNull()?.trim()
                        ?: item.metadata["allPhones"]?.split("|")?.firstOrNull()?.trim()
                    val allLabeled = item.metadata["allLabeledPhones"]
                    val email = item.metadata["primaryEmail"]
                    val subtitle = item.metadata["relationship"] ?: item.personName ?: "Local Contact"
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Call, contentDescription = null, tint = Color(0xFF5271E8), modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (!allLabeled.isNullOrBlank()) {
                        Text(allLabeled, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = Color(0xFF5271E8))
                    } else if (!phone.isNullOrBlank()) {
                        Text(phone, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Color(0xFF5271E8))
                    }
                    if (!email.isNullOrBlank()) {
                        Text("Email: $email", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!phone.isNullOrBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(intent)
                                    }
                                }
                            ) {
                                Icon(Icons.Default.Call, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Call")
                            }
                            val contactId = item.metadata["contactId"]
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val contactUri = if (!contactId.isNullOrBlank()) {
                                            Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, contactId)
                                        } else {
                                            Uri.parse(item.sourceUri)
                                        }
                                        val viewIntent = Intent(Intent.ACTION_VIEW, contactUri).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                        context.startActivity(viewIntent)
                                    }
                                }
                            ) {
                                Text("View Contact")
                            }
                            if (onCopyText != null) {
                                OutlinedButton(onClick = { onCopyText(phone) }) {
                                    Text("Copy")
                                }
                            }
                        }
                    }
                }

                DataSourceType.EMAIL -> {
                    val sender = item.metadata["sender"].orEmpty().ifBlank { item.personName ?: "Unknown sender" }
                    val dateLabel = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(item.timestamp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Email, contentDescription = null, tint = Color(0xFF5271E8), modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("$sender · $dateLabel", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    val previewText = item.metadata["snippet"].orEmpty().ifBlank { item.content }
                    val fullBody = item.metadata["body_excerpt"].orEmpty().ifBlank { item.content }
                    Text(
                        text = if (showFullBody) fullBody else previewText.take(180),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (fullBody.length > 180 || fullBody != previewText) {
                            TextButton(onClick = { showFullBody = !showFullBody }) {
                                Text(if (showFullBody) "Show snippet" else "Show full message")
                            }
                        }
                        FilledTonalButton(
                            onClick = { openExternalUri(context, item.sourceUri, "com.google.android.gm") }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open in Gmail")
                        }
                    }
                }

                DataSourceType.PHOTO_ALBUM -> {
                    val thumbUri = item.metadata["thumbnailUri"] ?: item.metadata["thumbnail_uri"] ?: item.sourceUri
                    val photoCount = item.metadata["photo_count"]
                    val dateLabel = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(item.timestamp))
                    var thumbnailBitmap by remember(thumbUri) { mutableStateOf<ImageBitmap?>(null) }
                    LaunchedEffect(thumbUri) {
                        if (!thumbUri.isNullOrBlank()) {
                            thumbnailBitmap = loadMediaThumbnailSafely(context, thumbUri)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (thumbnailBitmap != null) {
                            Image(
                                bitmap = thumbnailBitmap!!,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFE6FAFF),
                                modifier = Modifier.size(56.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = Color(0xFF0E7490))
                                }
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = listOfNotNull(photoCount?.let { "$it photos" }, dateLabel).joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    FilledTonalButton(
                        onClick = { openExternalUri(context, item.sourceUri) }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Open in Gallery")
                    }
                }

                DataSourceType.CALENDAR -> {
                    val startMs = item.metadata["start_ms"]?.toLongOrNull() ?: item.timestamp
                    val timeLabel = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()).format(Date(startMs))
                    val location = item.metadata["location"].orEmpty()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = Color(0xFF5271E8), modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(timeLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (location.isNotBlank()) {
                        Text("Location: $location", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(
                        onClick = {
                            val calUri = item.sourceUri ?: CalendarContract.CONTENT_URI.toString()
                            openExternalUri(context, calUri)
                        }
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Open Calendar")
                    }
                }

                DataSourceType.INSTALLED_APP -> {
                    val pkg = item.metadata["package_name"]
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Apps, contentDescription = null, tint = Color(0xFF5271E8), modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            if (!pkg.isNullOrBlank()) {
                                Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (!pkg.isNullOrBlank()) {
                        FilledTonalButton(
                            onClick = {
                                runCatching {
                                    context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }?.let { context.startActivity(it) }
                                }
                            }
                        ) {
                            Text("Open App")
                        }
                    }
                }

                DataSourceType.FILE -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Description, contentDescription = null, tint = Color(0xFF5271E8), modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(item.content.take(120), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (!item.sourceUri.isNullOrBlank()) {
                        FilledTonalButton(
                            onClick = { openExternalUri(context, item.sourceUri) }
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Open Document")
                        }
                    }
                }

                else -> Unit
            }
        }
    }
}

private fun openExternalUri(context: Context, uriString: String?, fallbackPackage: String? = null) {
    runCatching {
        val intent = if (!uriString.isNullOrBlank() && !uriString.startsWith("content://contacts/demo") && !uriString.startsWith("gmail://message/")) {
            Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else if (!fallbackPackage.isNullOrBlank()) {
            context.packageManager.getLaunchIntentForPackage(fallbackPackage)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            null
        }
        intent?.let { context.startActivity(it) }
    }
}

private suspend fun loadMediaThumbnailSafely(context: Context, uriString: String): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val uri = Uri.parse(uriString)
        val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            context.contentResolver.loadThumbnail(uri, Size(256, 256), null)
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }
        bmp?.asImageBitmap()
    }.getOrNull()
}
