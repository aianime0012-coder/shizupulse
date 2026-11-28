package com.shizu.power.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shizu.power.model.PowerProfile
import com.shizu.power.ui.theme.ShizuColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresetAdapter(
    profile: PowerProfile,
    maxSupportedHz: Int? = null,
    showCpuTags: Boolean = false,
    isActive: Boolean = false,
    enabled: Boolean = true,
    onApply: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val rawAccent = Color(profile.accentHex)
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val accent = if (isLight) lerp(rawAccent, Color(0xFF0B1018), 0.36f) else rawAccent
    val icon = when (profile.id) {
        "preset_eco" -> Icons.Rounded.Eco
        "preset_balanced" -> Icons.Rounded.Balance
        "preset_performance" -> Icons.Rounded.Speed
        "preset_gaming" -> Icons.Rounded.SportsEsports
        else -> Icons.Rounded.AutoAwesome
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) accent else MaterialTheme.colorScheme.outlineVariant,
        ),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isActive) 0.16f else 0.06f),
                            Color.Transparent,
                        )
                    )
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(accent.copy(alpha = 0.18f))
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (isActive) {
                                Surface(
                                    color = accent.copy(alpha = 0.2f),
                                    shape = CircleShape,
                                ) {
                                    Text(
                                        text = "ACTIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = accent,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            text = profile.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (onDelete != null) {
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete profile",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ProfileSpecPill(
                    text = if (profile.batterySaverEnabled) "Saver ON" else "Saver OFF",
                    highlight = profile.batterySaverEnabled,
                    accent = accent,
                )
                val effPeak = profile.peakRefreshRateHz?.toInt()?.let { hz ->
                    if (maxSupportedHz != null && hz > maxSupportedHz) maxSupportedHz else hz
                }
                val effMin = profile.minRefreshRateHz?.toInt()?.let { hz ->
                    if (maxSupportedHz != null && hz > maxSupportedHz) maxSupportedHz else hz
                }
                ProfileSpecPill(
                    text = when {
                        effMin != null && effPeak != null -> "$effMin–$effPeak Hz"
                        effPeak != null -> "Peak $effPeak Hz"
                        else -> "Auto Hz"
                    },
                )
                if (showCpuTags) {
                    profile.cpuGovernor?.let { ProfileSpecPill(text = "Gov $it") }
                    ProfileSpecPill(text = "CPU ${profile.cpuMaxFreqPercent}%")
                }
                ProfileSpecPill(text = "Anim ${profile.animationScale}x")
                ProfileSpecPill(text = "Freezer ${profile.freezerMode.settingValue}")
            }

            Button(
                onClick = onApply,
                enabled = enabled,
                shape = RoundedCornerShape(13.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isActive) MaterialTheme.colorScheme.surfaceContainerHigh else accent,
                    contentColor = if (isActive) accent else if (isLight) Color.White else Color(0xFF061016),
                ),
            ) {
                if (isActive) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Active · Re-apply", fontWeight = FontWeight.SemiBold)
                } else {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Activate ${profile.name}", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ProfileSpecPill(
    text: String,
    highlight: Boolean = false,
    accent: Color = ShizuColors.Emerald,
) {
    Surface(
        color = if (highlight) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(9.dp),
        border = BorderStroke(
            1.dp,
            if (highlight) accent.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
        ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
