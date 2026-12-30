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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shizu.power.R
import com.shizu.power.model.FreezerMode
import com.shizu.power.ui.ShizuUiState
import java.util.Locale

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
                        text = stringResource(R.string.tweaks_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.tweaks_subtitle),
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
                    Text(stringResource(R.string.action_sync), style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        item {
            TweakSectionCard(
                title = stringResource(R.string.section_power_thermal),
                icon = Icons.Rounded.BatterySaver,
                accent = primary,
            ) {
                ToggleRow(
                    title = stringResource(R.string.tweak_battery_saver_title),
                    subtitle = stringResource(R.string.tweak_battery_saver_sub),
                    checked = tweaks.batterySaverEnabled,
                    enabled = enabled,
                    onCheckedChange = onSetBatterySaver,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ToggleRow(
                    title = stringResource(R.string.tweak_fixed_perf_title),
                    subtitle = stringResource(
                        if (caps.fixedPerformanceSupported) R.string.tweak_fixed_perf_supported
                        else R.string.tweak_fixed_perf_unsupported
                    ),
                    checked = tweaks.fixedPerformanceMode,
                    enabled = enabled && caps.fixedPerformanceSupported,
                    onCheckedChange = onSetFixedPerformance,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ToggleRow(
                    title = stringResource(R.string.tweak_adaptive_battery_title),
                    subtitle = stringResource(R.string.tweak_adaptive_battery_sub),
                    checked = tweaks.adaptiveBattery,
                    enabled = enabled,
                    onCheckedChange = onSetAdaptiveBattery,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.tweak_thermal_bms_note_title),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.tweak_thermal_bms_note_body),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (isRootShell && caps.cpuPolicies.isNotEmpty()) {
            item {
                TweakSectionCard(
                    title = stringResource(R.string.section_cpu),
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
                                            text = stringResource(R.string.cpu_cluster, policy.affectedCpus.replace(" ", ",")),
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
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.cpu_scaling_gov),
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
                        text = stringResource(R.string.cpu_max_ceiling),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val percents = listOf(60, 75, 85, 100)
                    val activePct = primaryPolicy.maxFreqPercent
                    val closestPct = percents.minByOrNull { kotlin.math.abs(activePct - it) }
                        ?.takeIf { kotlin.math.abs(activePct - it) <= 6 }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        percents.forEach { pct ->
                            ShizuChoiceChip(
                                label = if (pct == 100) stringResource(R.string.cpu_max_100) else "$pct%",
                                selected = closestPct == pct,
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
                title = stringResource(R.string.section_display),
                icon = Icons.Rounded.DisplaySettings,
                accent = secondary,
            ) {
                val maxHz = caps.maxSupportedRefreshRateHz
                val subtitle = if (maxHz != null) {
                    stringResource(
                        R.string.display_detected_modes,
                        caps.supportedRefreshRatesHz.joinToString(", ") { "${it} Hz" }
                    )
                } else {
                    stringResource(R.string.display_fallback_sub)
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val autoLabel = stringResource(R.string.hz_auto)
                val cap60Label = stringResource(R.string.hz_60_cap)
                val peak90Label = stringResource(R.string.hz_90_peak)
                val peak120Label = stringResource(R.string.hz_120_peak)
                val lock120Label = stringResource(R.string.hz_120_lock)
                val peak144Label = stringResource(R.string.hz_144_peak)
                val allOptions: List<Triple<String, Float?, Float?>> = buildList {
                    add(Triple(autoLabel, null, null))
                    add(Triple(cap60Label, 60f, null))
                    val supported = caps.supportedRefreshRatesHz
                    if (supported.isEmpty() || supported.any { kotlin.math.abs(it - 90) <= 2 }) {
                        add(Triple(peak90Label, 90f, null))
                    }
                    if (supported.isEmpty() || supported.any { kotlin.math.abs(it - 120) <= 2 }) {
                        add(Triple(peak120Label, 120f, null))
                        add(Triple(lock120Label, 120f, 120f))
                    }
                    if (supported.any { kotlin.math.abs(it - 144) <= 2 }) {
                        add(Triple(peak144Label, 144f, null))
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    allOptions.forEach { (label, peak, min) ->
                        val peakMatch = (tweaks.peakRefreshRateHz == null && peak == null) ||
                            (tweaks.peakRefreshRateHz != null && peak != null && kotlin.math.abs(tweaks.peakRefreshRateHz - peak) < 1.5f)
                        val minMatch = (tweaks.minRefreshRateHz == null && min == null) ||
                            (tweaks.minRefreshRateHz != null && min != null && kotlin.math.abs(tweaks.minRefreshRateHz - min) < 1.5f)
                        ShizuChoiceChip(
                            label = label,
                            selected = peakMatch && minMatch,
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
                title = stringResource(R.string.section_animations),
                icon = Icons.Rounded.Animation,
                accent = tertiary,
            ) {
                Text(
                    text = stringResource(R.string.animations_sub),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val scales = listOf(0f, 0.5f, 1.0f, 1.5f)
                val activeLocale = Locale.getDefault()
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    scales.forEach { scale ->
                        val label = if (scale == 0f) {
                            stringResource(R.string.anim_instant)
                        } else {
                            "${String.format(activeLocale, "%.1f", scale)}x"
                        }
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
                title = stringResource(R.string.section_memory),
                icon = Icons.Rounded.Memory,
                accent = error,
            ) {
                Text(
                    text = stringResource(R.string.memory_freezer_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FreezerMode.entries.forEach { mode ->
                        val label = when (mode) {
                            FreezerMode.DEFAULT -> stringResource(R.string.freezer_default)
                            FreezerMode.ENABLED -> stringResource(R.string.freezer_enabled)
                            FreezerMode.DISABLED -> stringResource(R.string.freezer_disabled)
                        }
                        ShizuChoiceChip(
                            label = label,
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
                    Text(stringResource(R.string.action_trim_bg), fontWeight = FontWeight.SemiBold)
                }
            }
        }

        item {
            TweakSectionCard(
                title = stringResource(R.string.section_screen_charging),
                icon = Icons.Rounded.WbSunny,
                accent = primary,
            ) {
                ToggleRow(
                    title = stringResource(R.string.tweak_stay_awake_title),
                    subtitle = stringResource(R.string.tweak_stay_awake_sub),
                    checked = tweaks.stayAwakeWhileCharging,
                    enabled = enabled,
                    onCheckedChange = onSetStayAwake,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Text(
                    text = stringResource(R.string.tweak_screen_timeout_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val timeouts = listOf(
                    15 to stringResource(R.string.timeout_15s),
                    30 to stringResource(R.string.timeout_30s),
                    60 to stringResource(R.string.timeout_1m),
                    120 to stringResource(R.string.timeout_2m),
                    300 to stringResource(R.string.timeout_5m),
                )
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
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val chipContainer = if (isLight) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        accent.copy(alpha = 0.16f)
    }
    val chipLabel = if (isLight) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        accent
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(11.dp),
        label = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = chipContainer,
            selectedLabelColor = chipLabel,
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
