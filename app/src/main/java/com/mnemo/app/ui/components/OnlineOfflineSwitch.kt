package com.mnemo.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

val MnemoOnlineGreen = Color(0xFF16A34A)
val MnemoOfflineGrey = Color(0xFF8E95A2)

/**
 * Unified Material 3 Online/Offline mode toggle:
 * - Green track & badge when switched Online (internet active + ElevenLabs/cloud-assisted features enabled)
 * - Grey track & badge when Offline (instant fallback to on-device voice & local AI)
 */
@Composable
fun OnlineOfflineMaterialSwitch(
    isOnline: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val accent = if (isOnline) MnemoOnlineGreen else MnemoOfflineGrey
    val containerColor = if (isOnline) MnemoOnlineGreen.copy(alpha = 0.12f) else MnemoOfflineGrey.copy(alpha = 0.14f)

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (compact) 8.dp else 10.dp,
                end = if (compact) 4.dp else 6.dp,
                top = 2.dp,
                bottom = 2.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)
        ) {
            Text(
                text = if (isOnline) "Online" else "Offline",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
            Switch(
                checked = isOnline,
                onCheckedChange = onCheckedChange,
                modifier = if (compact) Modifier.scale(0.76f).size(width = 40.dp, height = 24.dp) else Modifier.scale(0.84f),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = MnemoOnlineGreen,
                    checkedBorderColor = MnemoOnlineGreen,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = MnemoOfflineGrey,
                    uncheckedBorderColor = MnemoOfflineGrey
                )
            )
        }
    }
}
