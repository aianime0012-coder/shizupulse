package com.shizu.power.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DisplaySettings
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shizu.power.model.FreezerMode
import com.shizu.power.ui.ShizuUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TweaksScreen(
    state: ShizuUiState,
    onRefreshTweaks: () -> Unit,
    onSetBatterySaver: (Boolean) -> Unit,
    onSetFixedPerformance: (Boolean) -> Unit,
    onSetAdaptiveBattery: (Boolean) -> Unit,
    onSetRefreshRate: (peakHz: Float?, minHz: Float?) -> Unit,
    onSetAnimationScale: (Float) -> Unit,
    onSetFreezerMode: (FreezerMode) -> Unit,
    onSetStayAwake: (Boolean) -> Unit,
    onSetScreenTimeout: (Int) -> Unit,
    onSetCpuGovernor: (String) -> Unit,
    onSetCpuMaxFreqPercent: (Int) -> Unit,
    onTrimBackgroundApps: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tweaks = state.currentTweaks
    val caps = state.capabilities
    val enabled = state.shizuku.isReady && !state.isBusy
    val isRootShell = state.shizuku.serviceUid == 0

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val error = MaterialTheme.colorScheme.error

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                ) {
                    Text(
                        text = "System Tweaks",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Live kernel & system properties via Shizuku",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = onRefreshTweaks,
                    enabled = enabled,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sync", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        item {
            TweakSectionCard(
                title = "Power & Thermal Policy",
                icon = Icons.Rounded.BatterySaver,
                accent = primary,
            ) {
                ToggleRow(
                    title = "Battery Saver Mode",
                    subtitle = "Throttles background jobs & standby power",
                    checked = tweaks.batterySaverEnabled,
                    enabled = enabled,
                    onCheckedChange = onSetBatterySaver,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ToggleRow(
                    title = "Fixed Performance Mode",
                    subtitle = if (caps.fixedPerformanceSupported) {
                        "Android 11+ · Locks sustained CPU/GPU ceiling"
                    } else {
                        "Not supported by this device's Power HAL"
                    },
                    checked = tweaks.fixedPerformanceMode,
                    enabled = enabled && caps.fixedPerformanceSupported,
                    onCheckedChange = onSetFixedPerformance,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ToggleRow(
                    title = "Adaptive Battery",
                    subtitle = "AI standby prediction for background apps",
                    checked = tweaks.adaptiveBattery,
                    enabled = enabled,
                    onCheckedChange = onSetAdaptiveBattery,
                )
            }
        }

        if (isRootShell && caps.cpuPolicies.isNotEmpty()) {
            item {
                TweakSectionCard(
                    title = "CPU Governor & Clock Cap",
                    icon = Icons.Rounded.Speed,
                    accent = secondary,
                ) {
                    val primaryPolicy = caps.cpuPolicies.first()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        caps.cpuPolicies.forEach { policy ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = "Cluster CPU ${policy.affectedCpus.replace(" ", ",")}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = "${policy.currentMaxFreqKhz / 1000} / ${policy.maxFreqKhz / 1000} MHz (${policy.maxFreqPercent}%)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = secondary,
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { policy.maxFreqPercent / 100f },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(CircleShape),
                                        color = secondary,
                                        trackColor = MaterialTheme.colorScheme.background,
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = "Scaling Governor",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        primaryPolicy.availableGovernors.forEach { gov ->
                            ShizuChoiceChip(
                                label = gov,
                                selected = (tweaks.cpuGovernor ?: primaryPolicy.currentGovernor) == gov,
                                accent = secondary,
                                enabled = enabled,
                                onClick = { onSetCpuGovernor(gov) },
                            )
                        }
                    }

                    Text(
                        text = "Max Clock Ceiling",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val percents = listOf(60, 75, 85, 100)
                    val activePct = primaryPolicy.maxFreqPercent
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        percents.forEach { pct ->
                            ShizuChoiceChip(
                                label = if (pct == 100) "100% (Max)" else "$pct%",
                                selected = kotlin.math.abs(activePct - pct) <= 6,
                                accent = secondary,
                                enabled = enabled,
                                onClick = { onSetCpuMaxFreqPercent(pct) },
                            )
                        }
                    }
                }
            }
        }

        item {
            TweakSectionCard(
                title = "Display Refresh Rate",
                icon = Icons.Rounded.DisplaySettings,
                accent = secondary,
            ) {
                val maxHz = caps.maxSupportedRefreshRateHz
                val subtitle = if (maxHz != null) {
                    "Detected panel modes: ${caps.supportedRefreshRatesHz.joinToString(", ") { "${it} Hz" }}"
                } else {
                    "Force peak or locked refresh rate (panel dependent)"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val allOptions: List<Triple<String, Float?, Float?>> = buildList {
                    add(Triple("Auto", null, null))
                    add(Triple("60 Hz Cap", 60f, null))
                    val supported = caps.supportedRefreshRatesHz
                    if (supported.isEmpty() || supported.any { it >= 90 }) {
                        add(Triple("90 Hz Peak", 90f, null))
                    }
                    if (supported.isEmpty() || supported.any { it >= 120 }) {
                        add(Triple("120 Hz Peak", 120f, null))
                        add(Triple("120 Hz Lock", 120f, 120f))
                    }
                    if (supported.any { it >= 144 }) {
                        add(Triple("144 Hz Peak", 144f, null))
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allOptions.forEach { (label, peak, min) ->
                        val selected = tweaks.peakRefreshRateHz == peak && tweaks.minRefreshRateHz == min
                        ShizuChoiceChip(
                            label = label,
                            selected = selected,
                            accent = secondary,
                            enabled = enabled,
                            onClick = { onSetRefreshRate(peak, min) },
                        )
                    }
                }
            }
        }

        item {
            TweakSectionCard(
                title = "UI Animation Speed",
                icon = Icons.Rounded.Animation,
                accent = tertiary,
            ) {
                Text(
                    text = "Window, transition, and animator duration scales",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val scales = listOf(0f, 0.5f, 1.0f, 1.5f)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    scales.forEach { scale ->
                        val label = if (scale == 0f) "0x (Instant)" else "${scale}x"
                        ShizuChoiceChip(
                            label = label,
                            selected = kotlin.math.abs(tweaks.animationScale - scale) < 0.05f,
                            accent = tertiary,
                            enabled = enabled,
                            onClick = { onSetAnimationScale(scale) },
                        )
                    }
                }
            }
        }

        item {
            TweakSectionCard(
                title = "Memory & Background Apps",
                icon = Icons.Rounded.Memory,
                accent = error,
            ) {
                Text(
                    text = "Cached Apps Freezer (Android 12+)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FreezerMode.entries.forEach { mode ->
                        ShizuChoiceChip(
                            label = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                            selected = tweaks.freezerMode == mode,
                            accent = error,
                            enabled = enabled,
                            onClick = { onSetFreezerMode(mode) },
                        )
                    }
                }

                Button(
                    onClick = onTrimBackgroundApps,
                    enabled = enabled,
                    shape = RoundedCornerShape(13.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                ) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Trim Background Processes (am kill-all)", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        item {
            TweakSectionCard(
                title = "Screen & Charging",
                icon = Icons.Rounded.WbSunny,
                accent = primary,
            ) {
                ToggleRow(
                    title = "Stay Awake While Charging",
                    subtitle = "Keep display awake on AC/USB/Wireless power",
                    checked = tweaks.stayAwakeWhileCharging,
                    enabled = enabled,
                    onCheckedChange = onSetStayAwake,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Text(
                    text = "Screen Off Timeout",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val timeouts = listOf(15 to "15s", 30 to "30s", 60 to "1m", 120 to "2m", 300 to "5m")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    timeouts.forEach { (sec, label) ->
                        ShizuChoiceChip(
                            label = label,
                            selected = tweaks.screenTimeoutSeconds == sec,
                            accent = primary,
                            enabled = enabled,
                            onClick = { onSetScreenTimeout(sec) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TweakSectionCard(
    title: String,
    icon: ImageVector,
    accent: Color,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            content()
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

@Composable
private fun ShizuChoiceChip(
    label: String,
    selected: Boolean,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(11.dp),
        label = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent.copy(alpha = 0.16f),
            selectedLabelColor = accent,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = accent.copy(alpha = 0.65f),
        ),
    )
}
