package com.mnemo.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mnemo.app.feature.voice.core.AudioLevelMeter
import com.mnemo.app.feature.voice.core.VoiceUiMode
import com.mnemo.app.ui.theme.LilacCoreViolet
import com.mnemo.app.ui.theme.LilacDeepPurple
import com.mnemo.app.ui.theme.LilacOrchid
import com.mnemo.app.ui.theme.LilacPinkGlow
import com.mnemo.app.ui.theme.MnemoBluePrimary
import com.mnemo.app.ui.theme.MnemoCyanAccent
import com.mnemo.app.ui.theme.MnemoLavenderAccent
import com.mnemo.app.ui.theme.MnemoSurfaceElevatedLight
import kotlin.math.cos
import kotlin.math.sin

/**
 * Geometric faceted crystal emblem reflecting Mnemo's Lilac Dawn purple-lavender-pink identity.
 */
@Composable
fun ObsidianFacetLogo(
    size: Dp = 76.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Left luminous facet
        val leftFacet = Path().apply {
            moveTo(w * 0.48f, h * 0.04f)
            lineTo(w * 0.14f, h * 0.46f)
            lineTo(w * 0.25f, h * 0.86f)
            lineTo(w * 0.56f, h * 0.96f)
            lineTo(w * 0.46f, h * 0.52f)
            close()
        }
        drawPath(
            path = leftFacet,
            brush = Brush.verticalGradient(listOf(LilacPinkGlow, LilacCoreViolet))
        )

        // Top-right bright orchid facet
        val topRightFacet = Path().apply {
            moveTo(w * 0.48f, h * 0.04f)
            lineTo(w * 0.86f, h * 0.40f)
            lineTo(w * 0.46f, h * 0.52f)
            close()
        }
        drawPath(
            path = topRightFacet,
            brush = Brush.linearGradient(listOf(LilacOrchid, LilacCoreViolet))
        )

        // Bottom-right depth purple facet
        val bottomRightFacet = Path().apply {
            moveTo(w * 0.86f, h * 0.40f)
            lineTo(w * 0.78f, h * 0.84f)
            lineTo(w * 0.56f, h * 0.96f)
            lineTo(w * 0.46f, h * 0.52f)
            close()
        }
        drawPath(
            path = bottomRightFacet,
            brush = Brush.verticalGradient(listOf(LilacCoreViolet, LilacDeepPurple))
        )
    }
}

/**
 * Animated Lilac Dawn AI Companion Orb reacting smoothly to assistant state and audio loudness.
 */
@Composable
fun MnemoCompanionOrb(
    mode: VoiceUiMode = VoiceUiMode.IDLE,
    level: Float = 0f,
    size: Dp = 58.dp,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestMode by rememberUpdatedState(mode)
    val latestLevel by rememberUpdatedState(level)
    var phase by remember { mutableFloatStateOf(0f) }
    var smoothed by remember { mutableFloatStateOf(0.05f) }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var lastNanos = 0L
            while (true) {
                withFrameNanos { frameNanos ->
                    if (lastNanos == 0L) {
                        lastNanos = frameNanos
                        return@withFrameNanos
                    }
                    val dt = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastNanos = frameNanos
                    val speed = when (latestMode) {
                        VoiceUiMode.IDLE -> 1.1f
                        VoiceUiMode.LISTENING -> 2.4f
                        VoiceUiMode.THINKING -> 3.0f
                        VoiceUiMode.SPEAKING -> 2.6f
                    }
                    phase += dt * speed
                    val target = when (latestMode) {
                        VoiceUiMode.IDLE -> 0.12f
                        VoiceUiMode.LISTENING -> latestLevel.coerceIn(0.1f, 1f)
                        VoiceUiMode.THINKING -> 0.45f
                        VoiceUiMode.SPEAKING -> 0.55f
                    }
                    smoothed = AudioLevelMeter.smoothLevel(smoothed, target)
                }
            }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = this.size.width
            val h = this.size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val baseRadius = (minOf(w, h) * 0.48f)
            val breathe = 1f + sin(phase) * (0.04f + 0.07f * smoothed)

            // Outer soft orchid-pink halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        LilacPinkGlow.copy(alpha = 0.28f + 0.16f * smoothed),
                        LilacOrchid.copy(alpha = 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(cx, cy),
                    radius = baseRadius * breathe * 1.15f
                ),
                radius = baseRadius * breathe * 1.15f,
                center = Offset(cx, cy)
            )

            // Main layered violet-orchid gradient sphere
            val orbRadius = baseRadius * 0.80f * (1f + 0.05f * smoothed)
            val shimmerOffset = Offset(
                cx + cos(phase * 0.8f) * orbRadius * 0.28f,
                cy + sin(phase * 0.8f) * orbRadius * 0.28f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(LilacPinkGlow, LilacOrchid, LilacCoreViolet, LilacDeepPurple),
                    center = shimmerOffset,
                    radius = orbRadius * 1.35f
                ),
                radius = orbRadius,
                center = Offset(cx, cy)
            )

            // Subtle inner top-left pearl highlight
            drawCircle(
                color = Color.White.copy(alpha = 0.30f),
                radius = orbRadius * 0.24f,
                center = Offset(cx - orbRadius * 0.30f, cy - orbRadius * 0.32f)
            )
        }
        Icon(
            imageVector = Icons.Default.Mic,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.92f),
            modifier = Modifier.size(size * 0.38f)
        )
    }
}

/**
 * Outlined capsule filter chip matching the pill strip (`All [count]`, `Files`, `Messages`, etc.).
 */
@Composable
fun ObsidianPillFilterChip(
    label: String,
    count: Int? = null,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val bgColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f) else MaterialTheme.colorScheme.surface

    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (count != null) {
                Surface(
                    shape = CircleShape,
                    color = if (selected) MnemoBluePrimary else MnemoSurfaceElevatedLight
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * Floating centered dual-capsule quick action dock: `[+] [Ask Mnemo]`.
 */
@Composable
fun ObsidianFloatingVoiceDock(
    onAddClick: () -> Unit,
    onVoiceClick: () -> Unit,
    isListening: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .size(48.dp)
                    .clickable(onClick = onAddClick),
                shape = CircleShape,
                color = MnemoSurfaceElevatedLight
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add memory",
                        tint = MnemoBluePrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .height(48.dp)
                    .clickable(onClick = onVoiceClick),
                shape = RoundedCornerShape(999.dp),
                color = if (isListening) MnemoCyanAccent else MnemoBluePrimary
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Ask Mnemo by voice",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (isListening) "Listening" else "Ask Mnemo",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        }
    }
}

/**
 * Quote callout with vertical blue accent bar cleanly harmonized with Light Theme.
 */
@Composable
fun ObsidianQuoteCallout(
    text: String,
    sourceLabel: String? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(MnemoBluePrimary)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!sourceLabel.isNullOrBlank()) {
                Text(
                    text = sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MnemoBluePrimary
                )
            }
        }
    }
}

@Composable
fun ObsidianCircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    size: Dp = 42.dp
) {
    Surface(
        modifier = Modifier
            .size(size)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
