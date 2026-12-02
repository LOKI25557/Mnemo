package com.mnemo.app.feature.bubble

import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mnemo.app.feature.voice.core.VoiceUiMode
import com.mnemo.app.feature.voice.core.toUiMode
import com.mnemo.app.ui.components.MnemoCompanionOrb
import com.mnemo.app.ui.components.RibbonWave
import com.mnemo.app.ui.theme.Emerald500
import com.mnemo.app.ui.theme.Indigo500
import com.mnemo.app.ui.theme.MnemoTheme
import com.mnemo.app.ui.theme.Sky400
import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.SourceReference

/**
 * Root Composable for the floating assistant overlay.
 * Renders either the compact collapsed bubble or the expanded assistant dialog.
 */
@Composable
fun FloatingAssistantOverlay(
    uiState: FloatingAssistantUiState,
    onBubbleClick: () -> Unit,
    onMinimizeClick: () -> Unit,
    onCloseClick: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSendQuery: (String) -> Unit,
    onVoiceClick: () -> Unit = {},
    onStopSpeakingClick: () -> Unit = {},
    onRetryVoiceClick: () -> Unit = {},
    onCancelVoiceClick: () -> Unit = {},
    onConfirmCorrectionClick: () -> Unit = {},
    onRejectCorrectionClick: () -> Unit = {}
) {
    MnemoTheme(darkTheme = false) {
        if (!uiState.isExpanded) {
            FloatingBubbleView(onClick = onBubbleClick, uiState = uiState)
        } else {
            ExpandedAssistantPanel(
                uiState = uiState,
                onMinimizeClick = onMinimizeClick,
                onCloseClick = onCloseClick,
                onQueryChange = onQueryChange,
                onSendQuery = onSendQuery,
                onVoiceClick = onVoiceClick,
                onStopSpeakingClick = onStopSpeakingClick,
                onRetryVoiceClick = onRetryVoiceClick,
                onCancelVoiceClick = onCancelVoiceClick,
                onConfirmCorrectionClick = onConfirmCorrectionClick,
                onRejectCorrectionClick = onRejectCorrectionClick
            )
        }
    }
}

/**
 * Minimalist circular floating AI companion orb with Lilac Dawn breathing glow.
 */
@Composable
fun FloatingBubbleView(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    uiState: FloatingAssistantUiState = FloatingAssistantUiState()
) {
    val effectiveMode = if (uiState.isLoading) VoiceUiMode.THINKING else uiState.voiceState.toUiMode()
    Box(
        modifier = modifier
            .size(64.dp)
            .shadow(elevation = 10.dp, shape = CircleShape)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center
    ) {
        MnemoCompanionOrb(
            mode = effectiveMode,
            level = uiState.audioLevel,
            size = 60.dp
        )

        // Pulsing green on-device readiness dot
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp)
                .size(9.dp)
                .clip(CircleShape)
                .background(Emerald500)
        )
    }
}

/**
 * Compact, modern floating dialog panel rendered above third-party applications.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpandedAssistantPanel(
    uiState: FloatingAssistantUiState,
    onMinimizeClick: () -> Unit,
    onCloseClick: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSendQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
    onVoiceClick: () -> Unit = {},
    onStopSpeakingClick: () -> Unit = {},
    onRetryVoiceClick: () -> Unit = {},
    onCancelVoiceClick: () -> Unit = {},
    onConfirmCorrectionClick: () -> Unit = {},
    onRejectCorrectionClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()

    Surface(
        modifier = modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth()
            .heightIn(min = 200.dp, max = 500.dp)
            .shadow(elevation = 16.dp, shape = RoundedCornerShape(24.dp)),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .padding(16.dp)
                .heightIn(min = 200.dp, max = 500.dp)
        ) {
            // Header: Branding, status, minimize and close actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = CircleShape,
                        color = Indigo500.copy(alpha = 0.15f),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = Sky400,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Mnemo",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (uiState.isCloudVoiceActive) Indigo500 else Emerald500)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = uiState.voiceModeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.isCloudVoiceActive) Indigo500 else Emerald500
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (uiState.isSpeaking) {
                        IconButton(
                            onClick = onStopSpeakingClick,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Stop speaking",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    IconButton(
                        onClick = onMinimizeClick,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Minimize to bubble",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    IconButton(
                        onClick = onCloseClick,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close floating assistant",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Body: Scrollable message conversation area
            Box(
                modifier = Modifier
                    .heightIn(min = 80.dp, max = 320.dp)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                ) {
                    if (uiState.isListening || uiState.isSpeaking || uiState.isLoading) {
                        val compactMode = when {
                            uiState.isLoading -> VoiceUiMode.THINKING
                            else -> uiState.voiceState.toUiMode()
                        }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                RibbonWave(
                                    level = uiState.audioLevel,
                                    mode = compactMode,
                                    modifier = Modifier.height(120.dp),
                                    lineCount = 7,
                                    strokeWidth = 2.4.dp
                                )
                                val waveStatus = when {
                                    uiState.modelLoadState == com.mnemo.app.feature.voice.stt.VoskModelLoader.ModelLoadState.EXTRACTING ->
                                        "Loading offline model..."
                                    uiState.partialTranscript.isNotBlank() -> uiState.partialTranscript
                                    uiState.isListening -> "Listening (${uiState.modelProfileLabel})"
                                    uiState.isLoading -> "Searching your memory"
                                    uiState.isSpeaking -> "Speaking"
                                    else -> ""
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = waveStatus,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (uiState.isListening) {
                                        androidx.compose.material3.TextButton(onClick = onCancelVoiceClick) {
                                            Text("Cancel", style = MaterialTheme.typography.labelSmall)
                                        }
                                        androidx.compose.material3.TextButton(onClick = onVoiceClick) {
                                            Text("Done", style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    uiState.correctedTranscriptPreview?.takeIf { it.isNotBlank() }?.let { preview ->
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.labelSmall,
                            color = Indigo500,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    uiState.pendingCorrectionPrompt?.let { prompt ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Indigo500.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Indigo500.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = prompt,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Confirm to remember this phrase locally inside encrypted storage.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onConfirmCorrectionClick,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Indigo500)
                                    ) {
                                        Text(
                                            text = "Yes, ${uiState.pendingCorrectionTarget ?: "Confirm"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onRejectCorrectionClick,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("Keep Raw", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    uiState.micStatusHint?.let { hint ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = hint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                if (!uiState.isPermissionMissing && !uiState.isListening) {
                                    androidx.compose.material3.TextButton(onClick = onRetryVoiceClick) {
                                        Text("Retry", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }

                    if (!uiState.hasResult && !uiState.isLoading && !uiState.isListening) {
                        // Initial Greeting & Suggestions
                        InitialGreetingCard(onSuggestionClick = { onSendQuery(it) })
                    }

                    // Display last submitted query
                    uiState.lastSubmittedQuery?.let { query ->
                        UserQueryBubble(query = query)
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    // Loading State
                    if (uiState.isLoading) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Sky400
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Consulting local memory...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Response Result
                    uiState.responseMessage?.let { message ->
                        AssistantResponseCard(
                            message = message,
                            requiresConfirmation = uiState.requiresConfirmation
                        )
                    }

                    // Actionable Contact / Result Cards inside Bubble Panel (Call + View Contact)
                    val contactItems = uiState.dataItems.filter { it.sourceType == DataSourceType.CONTACT }.take(4)
                    if (contactItems.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            contactItems.forEach { contact ->
                                FloatingContactQuickCard(
                                    contact = contact,
                                    onCallClick = { number ->
                                        runCatching {
                                            val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            context.startActivity(dial)
                                        }.onFailure {
                                            Toast.makeText(context, "Unable to open dialer", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    onViewContactClick = {
                                        runCatching {
                                            val contactId = contact.metadata["contactId"]
                                            val uri = if (!contactId.isNullOrBlank()) {
                                                Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, contactId)
                                            } else {
                                                Uri.parse(contact.sourceUri)
                                            }
                                            val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                            context.startActivity(viewIntent)
                                        }.onFailure {
                                            Toast.makeText(context, "Cannot open contact", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // Error Message
                    uiState.error?.let { err ->
                        ErrorResponseCard(error = err)
                    }

                    // Source References Provenance
                    if (uiState.sources.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Verified Local Sources:",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            uiState.sources.forEach { source ->
                                SourceChip(
                                    source = source,
                                    onClick = {
                                        if (source.sourceUri.isNotBlank()) {
                                            try {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(source.sourceUri)).apply {
                                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                context.startActivity(intent)
                                            } catch (e: Exception) {
                                                Toast.makeText(context, "Cannot open: ${source.title}", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bottom Input Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = uiState.queryInput,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            text = "Ask Mnemo...",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Sky400,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    maxLines = 3,
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (uiState.queryInput.isNotBlank() && !uiState.isLoading) {
                                onSendQuery(uiState.queryInput)
                            }
                        }
                    )
                )

                Spacer(modifier = Modifier.width(8.dp))

                // Microphone voice integration action (Vosk offline STT)
                IconButton(
                    onClick = onVoiceClick,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(
                            if (uiState.isListening) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                ) {
                    Icon(
                        imageVector = if (uiState.isListening) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = if (uiState.isListening) "Stop listening" else "Start listening",
                        tint = if (uiState.isListening) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                // Send Button
                IconButton(
                    onClick = {
                        if (uiState.queryInput.isNotBlank() && !uiState.isLoading) {
                            onSendQuery(uiState.queryInput)
                        }
                    },
                    enabled = uiState.queryInput.isNotBlank() && !uiState.isLoading,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Sky400,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Send Query",
                        tint = if (uiState.queryInput.isNotBlank() && !uiState.isLoading) Color.White else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InitialGreetingCard(
    onSuggestionClick: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Text(
            text = "Your Private Assistant",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Ask about contacts, calls, meetings, or offline files without leaving your current app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(14.dp))

        val suggestions = listOf(
            "Find Rahul's phone number",
            "What meetings do I have today?",
            "Show recent missed calls"
        )

        suggestions.forEach { suggestion ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clickable { onSuggestionClick(suggestion) }
            ) {
                Text(
                    text = "• $suggestion",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun UserQueryBubble(query: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
            color = Indigo500.copy(alpha = 0.25f),
            border = BorderStroke(1.dp, Indigo500.copy(alpha = 0.4f))
        ) {
            Text(
                text = query,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun AssistantResponseCard(
    message: String,
    requiresConfirmation: Boolean
) {
    val borderColor = if (requiresConfirmation) Color(0xFFF59E0B) else Sky400.copy(alpha = 0.3f)
    val bgColor = if (requiresConfirmation) Color(0xFFF59E0B).copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)

    Surface(
        shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (requiresConfirmation) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Clarification Requested",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFF59E0B)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
            }
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = 20.sp
            )
        }
    }
}

@Composable
private fun FloatingContactQuickCard(
    contact: com.mnemo.core.model.MemoryItem,
    onCallClick: (String) -> Unit,
    onViewContactClick: () -> Unit
) {
    val primaryPhone = contact.metadata["primaryPhone"]
        ?: contact.metadata["primary_phone"]
        ?: contact.metadata["phone_number"]
        ?: contact.metadata["allPhones"]?.split("|")?.firstOrNull()?.trim()
        ?: Regex("""\+?\d[\d\s\-()]{5,}\d""").find(contact.content)?.value?.trim()

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = contact.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (!primaryPhone.isNullOrBlank()) {
                    Text(
                        text = primaryPhone,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!primaryPhone.isNullOrBlank()) {
                    Button(
                        onClick = { onCallClick(primaryPhone) },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF5271E8),
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Call", style = MaterialTheme.typography.labelLarge)
                    }
                }
                OutlinedButton(
                    onClick = onViewContactClick,
                    shape = RoundedCornerShape(999.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Contacts, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View Contact", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ErrorResponseCard(error: com.mnemo.core.model.AssistantError) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = error.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            error.requiredPermission?.let { perm ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Requires permission: $perm",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
private fun SourceChip(
    source: SourceReference,
    onClick: () -> Unit
) {
    val (icon, color) = when (source.sourceType) {
        DataSourceType.CONTACT -> Icons.Default.Contacts to Indigo500
        DataSourceType.CALENDAR -> Icons.Default.CalendarMonth to Emerald500
        DataSourceType.CALL_LOG -> Icons.Default.Phone to Color(0xFF06B6D4)
        DataSourceType.MESSAGE -> Icons.Default.Message to Color(0xFFA855F7)
        DataSourceType.FILE -> Icons.Default.Folder to Color(0xFFF59E0B)
        DataSourceType.INSTALLED_APP -> Icons.Default.PhoneAndroid to Sky400
        DataSourceType.EMAIL -> Icons.Default.Email to Color(0xFFEA4335)
        DataSourceType.PHOTO_ALBUM -> Icons.Default.PhotoLibrary to Color(0xFFEC4899)
    }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = source.title.take(24),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
