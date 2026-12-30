package com.shizu.power.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shizu.power.R
import com.shizu.power.model.ChargeSource
import com.shizu.power.model.DeviceTelemetry
import com.shizu.power.model.PowerProfile
import com.shizu.power.model.ThermalStatus
import com.shizu.power.shizuku.ShizukuConnectionState
import com.shizu.power.shizuku.ShizukuErrorKind
import com.shizu.power.ui.ShizuUiState
import com.shizu.power.ui.components.PresetAdapter
import com.shizu.power.ui.theme.ShizuColors
import java.util.Locale

@Composable
fun ProfilesScreen(
    state: ShizuUiState,
    onRequestPermission: () -> Unit,
    onRefreshShizuku: () -> Unit,
    onRetryBind: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onRefreshTelemetry: () -> Unit,
    onApplyProfile: (PowerProfile) -> Unit,
    onCreateCustomProfile: (name: String, subtitle: String, accentHex: Long) -> Unit,
    onDeleteCustomProfile: (String) -> Unit,
    onRestoreSnapshot: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!state.shizuku.isReady) {
            item {
                ShizukuOnboardingCard(
                    status = state.shizuku,
                    onRequestPermission = onRequestPermission,
                    onRefresh = onRefreshShizuku,
                    onRetryBind = onRetryBind,
                    onOpenShizukuApp = onOpenShizukuApp,
                )
            }
        }

        item {
            TelemetryHeroCard(
                telemetry = state.telemetry,
                isReady = state.shizuku.isReady,
                onRefresh = onRefreshTelemetry,
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.profiles_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.profiles_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (state.hasSnapshot) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            IconButton(
                                onClick = onRestoreSnapshot,
                                enabled = state.shizuku.isReady && !state.isBusy,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Restore,
                                    contentDescription = stringResource(R.string.cd_restore_snapshot),
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { showCreateDialog = true },
                        enabled = state.shizuku.isReady && !state.isBusy,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_save), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        items(state.profiles, key = { it.id }) { profile ->
            PresetAdapter(
                profile = profile,
                maxSupportedHz = state.capabilities.maxSupportedRefreshRateHz,
                showCpuTags = state.shizuku.serviceUid == 0 && state.capabilities.cpuPolicies.isNotEmpty(),
                isActive = state.activeProfileId == profile.id,
                enabled = state.shizuku.isReady && !state.isBusy,
                onApply = { onApplyProfile(profile) },
                onDelete = if (!profile.isBuiltIn) {
                    { onDeleteCustomProfile(profile.id) }
                } else {
                    null
                },
            )
        }
    }

    if (showCreateDialog) {
        CreateProfileDialog(
            onDismiss = { showCreateDialog = false },
            onSave = { name, subtitle, accent ->
                onCreateCustomProfile(name, subtitle, accent)
                showCreateDialog = false
            },
        )
    }
}

@Composable
private fun ShizukuOnboardingCard(
    status: ShizukuConnectionState,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onRetryBind: () -> Unit,
    onOpenShizukuApp: () -> Unit,
) {
    val accent = when {
        status.bindTimedOut || !status.isBinderAlive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(accent.copy(alpha = 0.12f), Color.Transparent)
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
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (status.isBinderAlive && !status.bindTimedOut) Icons.Rounded.Shield else Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = accent,
                        )
                    }
                    Column {
                        Text(
                            text = when {
                                status.isBinderAlive && !status.hasPermission -> stringResource(R.string.onboarding_authorize_title)
                                status.isBinderAlive && status.bindTimedOut -> stringResource(R.string.onboarding_timeout_title)
                                status.isBinderAlive -> stringResource(R.string.onboarding_binding_title)
                                else -> stringResource(R.string.onboarding_inactive_title)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val resolvedError = when (status.errorKind) {
                            ShizukuErrorKind.NONE -> null
                            ShizukuErrorKind.NOT_INSTALLED -> stringResource(R.string.err_shizuku_not_installed)
                            ShizukuErrorKind.NOT_RUNNING -> stringResource(R.string.err_shizuku_not_running)
                            ShizukuErrorKind.PERMISSION_DENIED -> stringResource(R.string.err_permission_denied)
                            ShizukuErrorKind.SERVICE_STOPPED -> stringResource(R.string.err_service_stopped)
                            ShizukuErrorKind.BIND_TIMED_OUT -> stringResource(R.string.err_bind_timed_out, status.errorDetail.orEmpty())
                            ShizukuErrorKind.BIND_FAILED -> stringResource(R.string.err_bind_failed, status.errorDetail.orEmpty())
                        }
                        Text(
                            text = when {
                                status.isBinderAlive && !status.hasPermission ->
                                    stringResource(R.string.onboarding_authorize_desc)
                                status.isBinderAlive && status.bindTimedOut ->
                                    resolvedError ?: stringResource(R.string.onboarding_binding_desc)
                                status.isBinderAlive ->
                                    stringResource(R.string.onboarding_binding_desc)
                                else -> resolvedError ?: stringResource(R.string.onboarding_inactive_fallback)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = if (status.isBinderAlive && status.hasPermission) onRetryBind else onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_shizuku),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (status.isBinderAlive && !status.hasPermission) {
                Button(
                    onClick = onRequestPermission,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_authorize), fontWeight = FontWeight.Bold)
                }
            } else if (status.isBinderAlive && status.bindTimedOut) {
                OutlinedButton(
                    onClick = onRetryBind,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_retry_connection), color = accent)
                }
            } else if (!status.isBinderAlive) {
                OutlinedButton(
                    onClick = onOpenShizukuApp,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_open_shizuku), color = accent)
                }
            }
        }
    }
}

@Composable
private fun TelemetryHeroCard(
    telemetry: DeviceTelemetry?,
    isReady: Boolean,
    onRefresh: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(22.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
                            Color.Transparent,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.06f),
                        )
                    )
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = telemetry?.deviceModel?.ifBlank { stringResource(R.string.telemetry_default_title) }
                            ?: stringResource(R.string.telemetry_default_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = telemetry?.androidVersion?.ifBlank { stringResource(R.string.telemetry_standby) }
                                    ?: if (isReady) stringResource(R.string.telemetry_reading) else stringResource(R.string.telemetry_connect_shizuku),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            )
                        }
                        telemetry?.activeGovernor?.let { gov ->
                            val primary = MaterialTheme.colorScheme.primary
                            Surface(
                                color = primary.copy(alpha = 0.14f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, primary.copy(alpha = 0.35f)),
                            ) {
                                Text(
                                    text = gov,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = primary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    IconButton(
                        onClick = onRefresh,
                        enabled = isReady,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh_telemetry),
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (telemetry != null) {
                val activeLocale = Locale.getDefault()
                val chargeSub = when (telemetry.chargeSourceType) {
                    ChargeSource.AC_FAST -> stringResource(R.string.charge_ac_fast)
                    ChargeSource.USB -> stringResource(R.string.charge_usb)
                    ChargeSource.WIRELESS -> stringResource(R.string.charge_wireless)
                    ChargeSource.DOCK -> stringResource(R.string.charge_dock)
                    ChargeSource.BATTERY -> stringResource(R.string.charge_battery)
                    ChargeSource.UNKNOWN -> stringResource(R.string.charge_unknown)
                }
                val thermalSub = when (telemetry.thermalStatus) {
                    ThermalStatus.UNKNOWN -> stringResource(R.string.thermal_unknown)
                    ThermalStatus.COOL -> stringResource(R.string.thermal_cool)
                    ThermalStatus.WARM -> stringResource(R.string.thermal_warm)
                    ThermalStatus.MODERATE -> stringResource(R.string.thermal_moderate)
                    ThermalStatus.HOT -> stringResource(R.string.thermal_hot)
                    ThermalStatus.CRITICAL -> stringResource(R.string.thermal_critical)
                    ThermalStatus.EMERGENCY -> stringResource(R.string.thermal_emergency)
                    ThermalStatus.SHUTDOWN -> stringResource(R.string.thermal_shutdown)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BentoMetricTile(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.BatteryChargingFull,
                        label = stringResource(R.string.metric_battery),
                        value = if (telemetry.batteryLevel >= 0) "${telemetry.batteryLevel}%" else "--",
                        sub = chargeSub,
                        tint = MaterialTheme.colorScheme.primary,
                        progress = if (telemetry.batteryLevel >= 0) telemetry.batteryLevel / 100f else null,
                    )
                    val tempTint = when {
                        telemetry.batteryTempC >= 41f || telemetry.thermalSeverity >= 3 -> MaterialTheme.colorScheme.error
                        telemetry.batteryTempC >= 37f || telemetry.thermalSeverity >= 1 -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.secondary
                    }
                    BentoMetricTile(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.Thermostat,
                        label = stringResource(R.string.metric_thermal),
                        value = if (telemetry.batteryTempC >= 0f) {
                            String.format(activeLocale, "%.1f°C", telemetry.batteryTempC)
                        } else {
                            "--°C"
                        },
                        sub = thermalSub,
                        tint = tempTint,
                        progress = if (telemetry.batteryTempC >= 0f) {
                            ((telemetry.batteryTempC - 20f) / 30f).coerceIn(0.1f, 1f)
                        } else null,
                    )
                    BentoMetricTile(
                        modifier = Modifier.weight(1f),
                        icon = Icons.Rounded.Memory,
                        label = stringResource(R.string.metric_memory),
                        value = if (telemetry.memTotalMb > 0) {
                            String.format(activeLocale, "%.1f GB", telemetry.memUsedMb / 1024f)
                        } else {
                            "--"
                        },
                        sub = if (telemetry.memTotalMb > 0) {
                            stringResource(R.string.metric_of_gb, telemetry.memTotalMb / 1024f)
                        } else {
                            stringResource(R.string.metric_unavailable)
                        },
                        tint = MaterialTheme.colorScheme.tertiary,
                        progress = if (telemetry.memTotalMb > 0) telemetry.memUsedFraction else null,
                    )
                }

                if (telemetry.cpuFreqsMhz.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.cpu_live_clocks),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                val peakMhz = telemetry.cpuFreqsMhz.maxOrNull() ?: 0
                                Text(
                                    text = stringResource(R.string.cpu_peak_mhz, peakMhz),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                val maxFreq = telemetry.cpuFreqsMhz.maxOrNull()?.coerceAtLeast(2200) ?: 2800
                                val primaryColor = MaterialTheme.colorScheme.primary
                                val secondaryColor = MaterialTheme.colorScheme.secondary
                                val errorColor = MaterialTheme.colorScheme.error
                                val amberColor = MaterialTheme.colorScheme.tertiary

                                telemetry.cpuFreqsMhz.forEach { mhz ->
                                    val ratio = (mhz.toFloat() / maxFreq).coerceIn(0.18f, 1f)
                                    val barBrush = Brush.verticalGradient(
                                        colors = when {
                                            ratio > 0.8f -> listOf(errorColor, amberColor)
                                            ratio > 0.55f -> listOf(secondaryColor, primaryColor)
                                            else -> listOf(primaryColor, primaryColor.copy(alpha = 0.45f))
                                        }
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(30.dp)
                                                .clip(RoundedCornerShape(5.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.BottomCenter,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height((30 * ratio).dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(barBrush),
                                            )
                                        }
                                        Text(
                                            text = String.format(activeLocale, "%.1f", mhz / 1000f),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
}

@Composable
private fun BentoMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    sub: String,
    tint: Color,
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(15.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (progress != null) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = tint,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateProfileDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, subtitle: String, accentHex: Long) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    val accents = listOf(0xFF00E5A3L, 0xFF38BDF8L, 0xFFF59E0BL, 0xFFFB7185L, 0xFFA78BFAL)
    var selectedAccent by remember { mutableStateOf(accents.last()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text(stringResource(R.string.dialog_save_profile_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.label_profile_name)) },
                    placeholder = { Text(stringResource(R.string.hint_profile_name)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    label = { Text(stringResource(R.string.label_profile_desc)) },
                    placeholder = { Text(stringResource(R.string.hint_profile_desc)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.label_accent),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                    accents.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable { selectedAccent = hex },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                                    .border(
                                        width = if (selectedAccent == hex) 2.5.dp else 0.dp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, subtitle, selectedAccent) },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(stringResource(R.string.action_save_profile))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
