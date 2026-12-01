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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mnemo.app.ui.theme.LavenderPastel
import com.mnemo.app.ui.theme.LavenderSoft
import com.mnemo.app.ui.theme.ObsidianBorder
import com.mnemo.app.ui.theme.ObsidianCanvas
import com.mnemo.app.ui.theme.ObsidianSurfaceElevated
import com.mnemo.app.ui.theme.VioletDeep
import com.mnemo.app.ui.theme.VioletGlow
import com.mnemo.app.ui.theme.VioletHero
import com.mnemo.app.ui.theme.VioletPrimary

/**
 * Geometric faceted crystal emblem reflecting Mnemo's Obsidian-Violet identity.
 */
@Composable
fun ObsidianFacetLogo(
    size: Dp = 76.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Left bright facet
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
            brush = Brush.verticalGradient(listOf(LavenderPastel, VioletPrimary))
        )

        // Top-right deep violet facet
        val topRightFacet = Path().apply {
            moveTo(w * 0.48f, h * 0.04f)
            lineTo(w * 0.86f, h * 0.40f)
            lineTo(w * 0.46f, h * 0.52f)
            close()
        }
        drawPath(
            path = topRightFacet,
            brush = Brush.linearGradient(listOf(VioletGlow, VioletHero))
        )

        // Bottom-right shadow crystal facet
        val bottomRightFacet = Path().apply {
            moveTo(w * 0.86f, h * 0.40f)
            lineTo(w * 0.78f, h * 0.84f)
            lineTo(w * 0.56f, h * 0.96f)
            lineTo(w * 0.46f, h * 0.52f)
            close()
        }
        drawPath(
            path = bottomRightFacet,
            brush = Brush.verticalGradient(listOf(VioletHero, VioletDeep))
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
    val borderColor = if (selected) MaterialTheme.colorScheme.onBackground else ObsidianBorder
    val bgColor = if (selected) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f) else Color.Transparent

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
                    color = if (selected) VioletPrimary else ObsidianSurfaceElevated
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
 * Floating centered dual-capsule quick action dock: `[+] [Mic]` as featured in the reference UI.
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
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.8f)),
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
                color = ObsidianCanvas
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Add memory",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Surface(
                modifier = Modifier
                    .height(48.dp)
                    .clickable(onClick = onVoiceClick),
                shape = RoundedCornerShape(999.dp),
                color = if (isListening) VioletHero else LavenderPastel.copy(alpha = 0.24f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = "Ask Mnemo by voice",
                        tint = if (isListening) Color.White else LavenderSoft,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (isListening) "Listening" else "Ask Mnemo",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isListening) Color.White else LavenderSoft
                    )
                }
            }
        }
    }
}

/**
 * Quote callout with vertical violet bar matching the detail view callout block in the reference.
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
                .background(VioletPrimary)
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
    containerColor: Color = ObsidianSurfaceElevated,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    size: Dp = 42.dp
) {
    Surface(
        modifier = Modifier
            .size(size)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, ObsidianBorder.copy(alpha = 0.6f))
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
