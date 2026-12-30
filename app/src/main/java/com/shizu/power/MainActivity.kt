package com.shizu.power

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import com.shizu.power.data.ProfileRepository
import com.shizu.power.shizuku.ShizukuConnectionState
import com.shizu.power.ui.ShizuViewModel
import com.shizu.power.ui.components.ShizuPulseLogo
import com.shizu.power.ui.screens.AppsScreen
import com.shizu.power.ui.screens.LogsScreen
import com.shizu.power.ui.screens.ProfilesScreen
import com.shizu.power.ui.screens.SettingsScreen
import com.shizu.power.ui.screens.TweaksScreen
import com.shizu.power.ui.theme.ShizuColors
import com.shizu.power.ui.theme.ShizuTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class ShizuTab(
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    PROFILES(R.string.tab_profiles, Icons.Rounded.Bolt),
    TWEAKS(R.string.tab_tweaks, Icons.Rounded.Tune),
    APPS(R.string.tab_apps, Icons.Rounded.Apps),
    SETTINGS(R.string.tab_settings, Icons.Rounded.Settings),
    LOGS(R.string.tab_logs, Icons.Rounded.Terminal),
}

class MainActivity : ComponentActivity() {

    private val viewModel: ShizuViewModel by lazy {
        ViewModelProvider(this)[ShizuViewModel::class.java]
    }

    private val pickImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importProfilesFromUri(it) }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(ProfileRepository.applyLocaleToContext(newBase))
    }

    override fun onStart() {
        super.onStart()
        viewModel.setUiForeground(true)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResumeRefresh()
    }

    override fun onStop() {
        viewModel.setUiForeground(false)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val isDark by viewModel.darkTheme.collectAsState()
            ShizuTheme(darkTheme = isDark) {
                ShizuAppRoot(
                    viewModel = viewModel,
                    onLaunchImportPicker = {
                        pickImport.launch(arrayOf("application/json", "text/plain", "*/*"))
                    },
                    onRecreateActivity = { recreate() },
                )
            }
        }
    }
}

@Composable
private fun ShizuAppRoot(
    viewModel: ShizuViewModel,
    onLaunchImportPicker: () -> Unit,
    onRecreateActivity: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val isDark by viewModel.darkTheme.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val autoBatterySaver by viewModel.autoBatterySaver.collectAsState()
    val autoBatteryThreshold by viewModel.autoBatteryThreshold.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    var currentTab by rememberSaveable { mutableStateOf(ShizuTab.PROFILES) }

    BackHandler(enabled = currentTab != ShizuTab.PROFILES || state.appSearchQuery.isNotEmpty()) {
        when {
            currentTab == ShizuTab.APPS && state.appSearchQuery.isNotEmpty() -> viewModel.setAppSearchQuery("")
            currentTab != ShizuTab.PROFILES -> currentTab = ShizuTab.PROFILES
        }
    }

    val activeAccent = remember(state.activeProfileId, state.profiles, isDark) {
        if (isDark) {
            state.profiles.firstOrNull { it.id == state.activeProfileId }?.let { Color(it.accentHex) }
                ?: ShizuColors.Emerald
        } else {
            null
        }
    } ?: MaterialTheme.colorScheme.primary
    val animatedAccent by animateColorAsState(
        targetValue = activeAccent,
        animationSpec = tween(450),
        label = "activeAccent",
    )

    LaunchedEffect(viewModel) {
        var snackbarJob: Job? = null
        viewModel.messages.collect { message ->
            snackbarJob?.cancel()
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarJob = snackbarScope.launch {
                snackbarHostState.showSnackbar(message)
            }
        }
    }

    val bgColor = MaterialTheme.colorScheme.background
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        animatedAccent.copy(alpha = if (isDark) 0.09f else 0.12f),
                        Color.Transparent,
                        Color.Transparent,
                    )
                )
            )
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = if (isDark) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.inverseSurface,
                        contentColor = if (isDark) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.inverseOnSurface,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            },
            topBar = {
                ShizuTopBar(
                    status = state.shizuku,
                    isBusy = state.isBusy,
                    accent = animatedAccent,
                    onStatusClick = {
                        when {
                            !state.shizuku.isBinderAlive -> viewModel.openShizukuApp()
                            !state.shizuku.hasPermission -> viewModel.requestShizukuPermission()
                            !state.shizuku.isReady -> viewModel.retryShizukuBind()
                            else -> viewModel.refreshShizuku()
                        }
                    },
                )
            },
            bottomBar = {
                ShizuFloatingNavBar(
                    currentTab = currentTab,
                    accent = animatedAccent,
                    logCount = state.logs.size,
                    isDark = isDark,
                    onSelectTab = { currentTab = it },
                )
            },
        ) { innerPadding ->
            val contentModifier = Modifier.padding(innerPadding)
            when (currentTab) {
                ShizuTab.PROFILES -> ProfilesScreen(
                    state = state,
                    onRequestPermission = viewModel::requestShizukuPermission,
                    onRefreshShizuku = viewModel::refreshShizuku,
                    onRetryBind = viewModel::retryShizukuBind,
                    onOpenShizukuApp = viewModel::openShizukuApp,
                    onRefreshTelemetry = viewModel::refreshDeviceState,
                    onApplyProfile = viewModel::applyProfile,
                    onCreateCustomProfile = viewModel::saveCurrentAsCustomProfile,
                    onDeleteCustomProfile = viewModel::deleteCustomProfile,
                    onRestoreSnapshot = viewModel::restoreOriginalSnapshot,
                    modifier = contentModifier,
                )

                ShizuTab.TWEAKS -> TweaksScreen(
                    state = state,
                    onRefreshTweaks = viewModel::refreshDeviceState,
                    onSetBatterySaver = viewModel::setBatterySaver,
                    onSetFixedPerformance = viewModel::setFixedPerformanceMode,
                    onSetAdaptiveBattery = viewModel::setAdaptiveBattery,
                    onSetRefreshRate = viewModel::setRefreshRate,
                    onSetAnimationScale = viewModel::setAnimationScale,
                    onSetFreezerMode = viewModel::setFreezerMode,
                    onSetStayAwake = viewModel::setStayAwake,
                    onSetScreenTimeout = viewModel::setScreenTimeout,
                    onSetCpuGovernor = viewModel::setCpuGovernor,
                    onSetCpuMaxFreqPercent = viewModel::setCpuMaxFreqPercent,
                    onTrimBackgroundApps = viewModel::trimBackgroundApps,
                    modifier = contentModifier,
                )

                ShizuTab.APPS -> AppsScreen(
                    state = state,
                    onSearchChange = viewModel::setAppSearchQuery,
                    onSetGameMode = viewModel::setAppGameMode,
                    onSetStandbyBucket = viewModel::setAppStandbyBucket,
                    modifier = contentModifier,
                )

                ShizuTab.SETTINGS -> SettingsScreen(
                    state = state,
                    darkTheme = isDark,
                    appLanguage = appLanguage,
                    autoBatterySaver = autoBatterySaver,
                    autoBatteryThreshold = autoBatteryThreshold,
                    onThemeToggle = viewModel::setDarkTheme,
                    onLanguageChange = { tag ->
                        if (tag != appLanguage) {
                            viewModel.setAppLanguage(tag)
                            onRecreateActivity()
                        }
                    },
                    onAutoBatterySaverToggle = viewModel::setAutoBatterySaver,
                    onAutoBatteryThresholdChange = viewModel::setAutoBatteryThreshold,
                    onExportProfiles = viewModel::copyToClipboard,
                    onImportProfilesFromFile = onLaunchImportPicker,
                    onImportProfilesFromJson = viewModel::importProfilesFromJson,
                    onClearAllCustom = viewModel::clearAllCustomProfiles,
                    modifier = contentModifier,
                )

                ShizuTab.LOGS -> LogsScreen(
                    logs = state.logs,
                    onClearLogs = viewModel::clearLogs,
                    modifier = contentModifier,
                )
            }
        }
    }
}

@Composable
private fun ShizuTopBar(
    status: ShizukuConnectionState,
    isBusy: Boolean,
    accent: Color,
    onStatusClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
        ) {
            ShizuPulseLogo(
                size = 38.dp,
                cornerRadius = 11.dp,
                borderColor = accent.copy(alpha = 0.5f),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.app_name).uppercase(),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.app_subtitle),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = accent,
                )
            }

            val pillColor = when {
                status.isReady -> MaterialTheme.colorScheme.primary
                status.bindTimedOut || !status.isBinderAlive -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.tertiary
            }
            val pillLabel = when {
                status.isReady && status.serviceUid == 0 -> stringResource(R.string.pill_root)
                status.isReady && status.usingRemoteProcessFallback -> stringResource(R.string.pill_shell_fallback, status.serviceUid)
                status.isReady -> stringResource(R.string.pill_shell, status.serviceUid)
                status.isBinderAlive && !status.hasPermission -> stringResource(R.string.pill_authorize)
                status.isBinderAlive && status.bindTimedOut -> stringResource(R.string.pill_retry)
                status.isBinderAlive -> stringResource(R.string.pill_binding)
                else -> stringResource(R.string.pill_offline)
            }

            Box(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(onClick = onStatusClick),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = pillColor.copy(alpha = 0.14f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, pillColor.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(pillColor),
                        )
                        Text(
                            text = pillLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            color = pillColor,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShizuFloatingNavBar(
    currentTab: ShizuTab,
    accent: Color,
    logCount: Int,
    isDark: Boolean,
    onSelectTab: (ShizuTab) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Surface(
            color = if (isDark) {
                ShizuColors.SurfaceGlass
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
            },
            shape = RoundedCornerShape(26.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = if (isDark) 10.dp else 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShizuTab.entries.forEach { tab ->
                    val selected = currentTab == tab
                    val bgColor by animateColorAsState(
                        targetValue = if (selected) accent.copy(alpha = 0.16f) else Color.Transparent,
                        animationSpec = tween(220),
                        label = "tabBg",
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(220),
                        label = "tabTint",
                    )

                    val tabLabel = stringResource(tab.labelRes)
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(bgColor)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelectTab(tab) },
                            )
                            .padding(horizontal = if (selected) 10.dp else 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tabLabel,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp),
                        )
                        if (selected) {
                            Text(
                                text = if (tab == ShizuTab.LOGS && logCount > 0) stringResource(R.string.tab_logs_count, logCount) else tabLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = contentColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
