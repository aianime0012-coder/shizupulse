package com.shizu.power.ui.screens

import android.os.Build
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.shizu.power.R
import com.shizu.power.model.AppPowerItem
import com.shizu.power.model.GameModeSetting
import com.shizu.power.model.StandbyBucket
import com.shizu.power.shizuku.CommandLogEntry
import com.shizu.power.ui.ShizuUiState

@Composable
fun AppsScreen(
    state: ShizuUiState,
    onSearchChange: (String) -> Unit,
    onSetGameMode: (packageName: String, GameModeSetting) -> Unit,
    onSetStandbyBucket: (packageName: String, StandbyBucket) -> Unit,
    modifier: Modifier = Modifier,
) {
    var gamesOnly by remember { mutableStateOf(false) }

    val filteredApps = remember(state.apps, state.appSearchQuery, gamesOnly) {
        val q = state.appSearchQuery.trim().lowercase()
        state.apps.filter { app ->
            (!gamesOnly || app.isGame) &&
                (q.isEmpty() || app.label.lowercase().contains(q) || app.packageName.lowercase().contains(q))
        }
    }

    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val errorColor = MaterialTheme.colorScheme.error
    val secondaryColor = MaterialTheme.colorScheme.secondary

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.size(8.dp))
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
                    text = stringResource(R.string.apps_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.apps_subtitle, filteredApps.size),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilterChip(
                selected = gamesOnly,
                onClick = { gamesOnly = !gamesOnly },
                shape = CircleShape,
                leadingIcon = {
                    Icon(
                        Icons.Rounded.SportsEsports,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                label = { Text(stringResource(R.string.filter_games)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = if (isLight) MaterialTheme.colorScheme.errorContainer else errorColor.copy(alpha = 0.16f),
                    selectedLabelColor = if (isLight) MaterialTheme.colorScheme.onErrorContainer else errorColor,
                    selectedLeadingIconColor = if (isLight) MaterialTheme.colorScheme.onErrorContainer else errorColor,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = gamesOnly,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                    selectedBorderColor = errorColor.copy(alpha = 0.7f),
                ),
            )
        }
        Spacer(Modifier.size(10.dp))

        OutlinedTextField(
            value = state.appSearchQuery,
            onValueChange = onSearchChange,
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            trailingIcon = {
                if (state.appSearchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_clear_search),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            placeholder = { Text(stringResource(R.string.search_apps_hint)) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = secondaryColor,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.size(12.dp))

        if (state.isLoadingApps && state.apps.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(color = secondaryColor)
                    Text(
                        text = stringResource(R.string.apps_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (filteredApps.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val hasFilter = state.appSearchQuery.isNotBlank() || gamesOnly
                    Text(
                        text = stringResource(
                            if (hasFilter) R.string.apps_empty_filtered else R.string.apps_empty_none
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasFilter) {
                        OutlinedButton(
                            onClick = {
                                onSearchChange("")
                                gamesOnly = false
                            },
                            shape = CircleShape,
                        ) {
                            Text(stringResource(R.string.action_clear_filters))
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(filteredApps, key = { it.packageName }) { app ->
                    AppPowerCard(
                        app = app,
                        enabled = state.shizuku.isReady && !state.isBusy,
                        onSetGameMode = { mode -> onSetGameMode(app.packageName, mode) },
                        onSetStandbyBucket = { bucket -> onSetStandbyBucket(app.packageName, bucket) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppPowerCard(
    app: AppPowerItem,
    enabled: Boolean,
    onSetGameMode: (GameModeSetting) -> Unit,
    onSetStandbyBucket: (StandbyBucket) -> Unit,
) {
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val avatarColor = if (app.isGame) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val gameModeSupported = Build.VERSION.SDK_INT >= 31

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(avatarColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (app.isGame) {
                        Icon(
                            Icons.Rounded.SportsEsports,
                            contentDescription = null,
                            tint = avatarColor,
                            modifier = Modifier.size(20.dp),
                        )
                    } else {
                        Text(
                            text = app.label.firstOrNull()?.uppercase() ?: "A",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = avatarColor,
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = app.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (app.isGame) {
                    Surface(
                        color = avatarColor.copy(alpha = 0.15f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, avatarColor.copy(alpha = 0.4f)),
                    ) {
                        Text(
                            text = stringResource(R.string.badge_game),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = avatarColor,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            if (app.isGame && gameModeSupported) {
                Text(
                    text = stringResource(R.string.label_game_mode),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GameModeSetting.entries.forEach { mode ->
                        val modeLabel = when (mode) {
                            GameModeSetting.STANDARD -> stringResource(R.string.game_mode_standard)
                            GameModeSetting.PERFORMANCE -> stringResource(R.string.game_mode_performance)
                            GameModeSetting.BATTERY -> stringResource(R.string.game_mode_battery)
                        }
                        FilterChip(
                            selected = app.gameMode == mode,
                            onClick = { onSetGameMode(mode) },
                            enabled = enabled,
                            shape = RoundedCornerShape(10.dp),
                            label = { Text(modeLabel) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (isLight) MaterialTheme.colorScheme.tertiaryContainer else tertiaryColor.copy(alpha = 0.16f),
                                selectedLabelColor = if (isLight) MaterialTheme.colorScheme.onTertiaryContainer else tertiaryColor,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = enabled,
                                selected = app.gameMode == mode,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                                selectedBorderColor = tertiaryColor.copy(alpha = 0.65f),
                            ),
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.label_standby_bucket),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StandbyBucket.entries.forEach { bucket ->
                    val bucketLabel = when (bucket) {
                        StandbyBucket.ACTIVE -> stringResource(R.string.bucket_active)
                        StandbyBucket.WORKING_SET -> stringResource(R.string.bucket_working_set)
                        StandbyBucket.FREQUENT -> stringResource(R.string.bucket_frequent)
                        StandbyBucket.RARE -> stringResource(R.string.bucket_rare)
                        StandbyBucket.RESTRICTED -> stringResource(R.string.bucket_restricted)
                    }
                    FilterChip(
                        selected = app.standbyBucket == bucket,
                        onClick = { onSetStandbyBucket(bucket) },
                        enabled = enabled,
                        shape = RoundedCornerShape(10.dp),
                        label = { Text(bucketLabel) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = if (isLight) MaterialTheme.colorScheme.secondaryContainer else secondaryColor.copy(alpha = 0.16f),
                            selectedLabelColor = if (isLight) MaterialTheme.colorScheme.onSecondaryContainer else secondaryColor,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = enabled,
                            selected = app.standbyBucket == bucket,
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = secondaryColor.copy(alpha = 0.65f),
                        ),
                    )
                }
            }
        }
    }
}

@Composable
fun LogsScreen(
    logs: List<CommandLogEntry>,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(primary.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Terminal, contentDescription = null, tint = primary)
                }
                Column {
                    Text(
                        text = stringResource(R.string.logs_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.logs_subtitle, logs.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            OutlinedButton(
                onClick = onClearLogs,
                enabled = logs.isNotEmpty(),
                shape = CircleShape,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.action_clear), style = MaterialTheme.typography.labelMedium)
            }
        }

        if (logs.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.logs_empty_title),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleMedium,
                        color = primary,
                    )
                    Text(
                        text = stringResource(R.string.logs_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(logs, key = { it.id }) { entry ->
                    LogEntryCard(entry)
                }
            }
        }
    }
}

@Composable
private fun LogEntryCard(entry: CommandLogEntry) {
    val badgeColor = if (entry.isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = badgeColor.copy(alpha = 0.14f),
                    shape = CircleShape,
                ) {
                    Text(
                        text = if (entry.isSuccess) {
                            stringResource(R.string.log_ok, entry.durationMs)
                        } else {
                            stringResource(R.string.log_err, entry.exitCode, entry.durationMs)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = "uid=${entry.uid}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "$ ${entry.command}",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (entry.stdout.isNotBlank()) {
                Text(
                    text = entry.stdout.take(400),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (entry.stderr.isNotBlank()) {
                Text(
                    text = entry.stderr.take(300),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
