package com.shizu.power.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shizu.power.R
import com.shizu.power.data.PowerProfileCodec
import com.shizu.power.data.ProfileRepository
import com.shizu.power.engine.ApplyReport
import com.shizu.power.engine.EngineActionKind
import com.shizu.power.engine.ShizuEngine
import com.shizu.power.model.AppPowerItem
import com.shizu.power.model.CurrentDeviceTweaks
import com.shizu.power.model.DeviceCapabilities
import com.shizu.power.model.DeviceTelemetry
import com.shizu.power.model.FreezerMode
import com.shizu.power.model.GameModeSetting
import com.shizu.power.model.PowerProfile
import com.shizu.power.model.PresetProfiles
import com.shizu.power.model.StandbyBucket
import com.shizu.power.shizuku.CommandLogEntry
import com.shizu.power.shizuku.ShizukuConnectionState
import com.shizu.power.shizuku.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID

data class ShizuUiState(
    val shizuku: ShizukuConnectionState = ShizukuConnectionState(),
    val profiles: List<PowerProfile> = PresetProfiles.all,
    val activeProfileId: String? = null,
    val hasSnapshot: Boolean = false,
    val telemetry: DeviceTelemetry? = null,
    val capabilities: DeviceCapabilities = DeviceCapabilities(
        fixedPerformanceSupported = Build.VERSION.SDK_INT >= 30
    ),
    val currentTweaks: CurrentDeviceTweaks = CurrentDeviceTweaks(),
    val isBusy: Boolean = false,
    val isLoadingApps: Boolean = true,
    val apps: List<AppPowerItem> = emptyList(),
    val appSearchQuery: String = "",
    val logs: List<CommandLogEntry> = emptyList(),
)

class ShizuViewModel(application: Application) : AndroidViewModel(application) {

    private val shizukuManager = ShizukuManager(application.applicationContext)
    private val engine = ShizuEngine(shizukuManager)
    val repository = ProfileRepository(application.applicationContext)

    private val actionMutex = Mutex()
    private var busyCounter = 0

    private val _uiState = MutableStateFlow(ShizuUiState())
    val uiState: StateFlow<ShizuUiState> = _uiState.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val _darkTheme = MutableStateFlow(repository.getDarkTheme())
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _autoBatterySaver = MutableStateFlow(repository.getAutoBatterySaver())
    val autoBatterySaver: StateFlow<Boolean> = _autoBatterySaver.asStateFlow()

    private val _autoBatteryThreshold = MutableStateFlow(repository.getAutoBatteryThreshold())
    val autoBatteryThreshold: StateFlow<Int> = _autoBatteryThreshold.asStateFlow()

    private val _appLanguage = MutableStateFlow(repository.getAppLanguage())
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    private val isUiForeground = MutableStateFlow(true)
    private val appsLoaded = MutableStateFlow(false)
    private var autoSaverTriggeredInCycle = false
    private val pendingAppStandbyEdits = mutableSetOf<String>()
    private val pendingGameModeEdits = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            val (profiles, activeId, hasSnap) = withContext(Dispatchers.IO) {
                Triple(
                    repository.loadAllProfiles(),
                    repository.getActiveProfileId(),
                    repository.hasOriginalSnapshot(),
                )
            }
            _uiState.update {
                it.copy(
                    profiles = profiles,
                    activeProfileId = activeId,
                    hasSnapshot = hasSnap,
                )
            }
        }

        viewModelScope.launch {
            shizukuManager.state.collect { conn ->
                _uiState.update { it.copy(shizuku = conn) }
            }
        }

        viewModelScope.launch {
            shizukuManager.logs.collect { entries ->
                _uiState.update { it.copy(logs = entries) }
            }
        }

        // Foreground-aware telemetry + initial device sync (avoids duplicate restarts on fallback -> UserService)
        val readyFlow = shizukuManager.state.map { it.isReady }.distinctUntilChanged()
        viewModelScope.launch {
            combine(readyFlow, isUiForeground) { ready, fg -> ready && fg }
                .distinctUntilChanged()
                .collectLatest { active ->
                    if (active) {
                        refreshDeviceStateInternal()
                        while (isActive) {
                            delay(TELEMETRY_POLL_MS)
                            refreshTelemetryOnly()
                        }
                    }
                }
        }

        // Coordinate app list load + Shizuku readiness cleanly so buckets & game modes are never missed
        viewModelScope.launch {
            combine(readyFlow, appsLoaded) { ready, loaded -> ready && loaded }
                .distinctUntilChanged()
                .collectLatest { canReadApps ->
                    if (canReadApps) {
                        refreshAppStatesInternal()
                    }
                }
        }

        // Reactive Auto Battery Saver with charging guard + hysteresis latch
        viewModelScope.launch {
            combine(
                _uiState.map { it.shizuku.isReady to it.telemetry }.distinctUntilChanged(),
                _autoBatterySaver,
                _autoBatteryThreshold,
            ) { (ready, telemetry), enabled, threshold ->
                Triple(ready, telemetry, enabled to threshold)
            }.collect { (ready, telemetry, settings) ->
                val (enabled, threshold) = settings
                if (!ready || !enabled || telemetry == null) {
                    if (!enabled) autoSaverTriggeredInCycle = false
                    return@collect
                }
                val level = telemetry.batteryLevel
                if (level <= 0) return@collect

                if (telemetry.isCharging || level >= threshold + AUTO_SAVER_HYSTERESIS_PCT) {
                    autoSaverTriggeredInCycle = false
                    return@collect
                }

                if (level <= threshold && !autoSaverTriggeredInCycle &&
                    _uiState.value.activeProfileId != PresetProfiles.ECO_WHISPER.id
                ) {
                    autoSaverTriggeredInCycle = true
                    applyProfile(PresetProfiles.ECO_WHISPER)
                }
            }
        }

        loadInstalledApps()
    }

    fun setUiForeground(foreground: Boolean) {
        isUiForeground.value = foreground
    }

    fun onResumeRefresh() {
        shizukuManager.refreshStatus()
        if (_uiState.value.shizuku.isReady) {
            refreshDeviceState()
            loadInstalledApps()
        }
    }

    fun refreshShizuku() {
        shizukuManager.refreshStatus()
    }

    fun retryShizukuBind() {
        shizukuManager.retryServiceBind()
    }

    fun requestShizukuPermission() {
        shizukuManager.requestPermission()
    }

    fun openShizukuApp() {
        val ctx = getApplication<Application>()
        val targetPkg = shizukuManager.detectInstalledProviderPackage() ?: ShizukuManager.SHIZUKU_PACKAGE
        val intent = ctx.packageManager.getLaunchIntentForPackage(targetPkg)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } else {
            _messages.trySend(localizedContext().getString(R.string.msg_shizuku_not_installed))
        }
    }

    fun setAppLanguage(languageTag: String) {
        repository.setAppLanguage(languageTag)
        _appLanguage.value = languageTag
    }

    private fun localizedContext(): Context =
        ProfileRepository.applyLocaleToContext(getApplication<Application>())

    fun refreshDeviceState() {
        viewModelScope.launch {
            withBusyIndicator {
                actionMutex.withLock {
                    refreshDeviceStateInternal()
                }
            }
        }
    }

    private suspend fun refreshDeviceStateInternal() {
        val fixedPerfSupported = _uiState.value.capabilities.fixedPerformanceSupported
        val telemetry = engine.readTelemetry()
        val tweaks = engine.readCurrentTweaks()
        val caps = engine.readCapabilities(fixedPerformanceSupported = fixedPerfSupported)
        val isRoot = _uiState.value.shizuku.serviceUid == 0
        if (tweaks != null) {
            withContext(Dispatchers.IO) {
                repository.saveOriginalSnapshotIfAbsent(tweaks, isRootShell = isRoot)
            }
        }
        _uiState.update { state ->
            state.copy(
                telemetry = telemetry ?: state.telemetry,
                currentTweaks = tweaks ?: state.currentTweaks,
                capabilities = caps ?: state.capabilities,
                hasSnapshot = repository.hasOriginalSnapshot(),
            )
        }
    }

    private suspend fun refreshTelemetryOnly() {
        val telemetry = engine.readTelemetry() ?: return
        _uiState.update { it.copy(telemetry = telemetry) }
    }

    private suspend fun refreshAppStatesInternal() {
        val snapshotApps = _uiState.value.apps
        if (snapshotApps.isEmpty()) return
        val pkgs = snapshotApps.map { it.packageName }
        val gamePkgs = snapshotApps.filter { it.isGame }.map { it.packageName }

        val buckets = engine.readAppStandbyBuckets(pkgs)
        val gameModes = engine.readAppGameModes(gamePkgs)
        if (buckets.isEmpty() && gameModes.isEmpty()) return

        _uiState.update { state ->
            state.copy(
                apps = state.apps.map { app ->
                    val newBucket = if (app.packageName !in pendingAppStandbyEdits) {
                        buckets[app.packageName]
                    } else null
                    val newMode = if (app.packageName !in pendingGameModeEdits) {
                        gameModes[app.packageName]
                    } else null
                    app.copy(
                        standbyBucket = newBucket ?: app.standbyBucket,
                        gameMode = newMode ?: app.gameMode,
                    )
                }
            )
        }
    }

    fun applyProfile(profile: PowerProfile) {
        runAction {
            if (!ensureSnapshotCaptured()) {
                _messages.trySend(localizedContext().getString(R.string.msg_snapshot_failed))
                return@runAction
            }
            val caps = _uiState.value.capabilities
            val isRoot = _uiState.value.shizuku.serviceUid == 0
            val report = engine.applyProfile(profile, capabilities = caps, isRootShell = isRoot)
            handleCapabilitiesFeedback(report)
            val newActiveId = if (report.allSucceeded) profile.id else null
            withContext(Dispatchers.IO) {
                repository.setActiveProfileId(newActiveId)
            }
            val refreshed = engine.readCurrentTweaks()
            val refreshedCaps = engine.readCapabilities(
                fixedPerformanceSupported = _uiState.value.capabilities.fixedPerformanceSupported
            )
            _uiState.update { state ->
                state.copy(
                    activeProfileId = newActiveId,
                    currentTweaks = refreshed ?: state.currentTweaks,
                    capabilities = refreshedCaps ?: state.capabilities,
                    hasSnapshot = repository.hasOriginalSnapshot(),
                )
            }
            emitReportToast(report, localizedProfileName(profile))
        }
    }

    fun saveCurrentAsCustomProfile(name: String, subtitle: String, accentHex: Long) {
        val trimmed = name.trim()
        val ctx = localizedContext()
        if (trimmed.isEmpty()) {
            _messages.trySend(ctx.getString(R.string.msg_profile_name_empty))
            return
        }
        val profile = _uiState.value.currentTweaks.toProfile(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = trimmed,
            subtitle = subtitle.ifBlank { ctx.getString(R.string.msg_custom_profile_subtitle) },
            accentHex = accentHex,
        )
        viewModelScope.launch {
            val all = withContext(Dispatchers.IO) {
                repository.saveCustomProfile(profile)
                repository.setActiveProfileId(profile.id)
                repository.loadAllProfiles()
            }
            _uiState.update {
                it.copy(
                    profiles = all,
                    activeProfileId = profile.id,
                )
            }
            _messages.trySend(ctx.getString(R.string.msg_profile_saved, profile.name))
        }
    }

    fun deleteCustomProfile(id: String) {
        viewModelScope.launch {
            val (all, activeId) = withContext(Dispatchers.IO) {
                repository.deleteCustomProfile(id)
                repository.loadAllProfiles() to repository.getActiveProfileId()
            }
            _uiState.update {
                it.copy(
                    profiles = all,
                    activeProfileId = activeId,
                )
            }
            _messages.trySend(localizedContext().getString(R.string.msg_profile_removed))
        }
    }

    fun clearAllCustomProfiles() {
        viewModelScope.launch {
            val (all, activeId) = withContext(Dispatchers.IO) {
                repository.clearAllCustomProfiles()
                repository.loadAllProfiles() to repository.getActiveProfileId()
            }
            _uiState.update {
                it.copy(
                    profiles = all,
                    activeProfileId = activeId,
                )
            }
            _messages.trySend(localizedContext().getString(R.string.msg_profiles_cleared))
        }
    }

    fun restoreOriginalSnapshot() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) { repository.loadOriginalSnapshot() }
            if (snapshot == null) {
                _messages.trySend(localizedContext().getString(R.string.msg_no_snapshot))
                return@launch
            }
            runAction {
                val report = engine.applyProfile(
                    profile = snapshot,
                    capabilities = _uiState.value.capabilities,
                    isRootShell = _uiState.value.shizuku.serviceUid == 0,
                )
                handleCapabilitiesFeedback(report)
                withContext(Dispatchers.IO) {
                    repository.setActiveProfileId(null)
                }
                val refreshed = engine.readCurrentTweaks()
                val refreshedCaps = engine.readCapabilities(
                    fixedPerformanceSupported = _uiState.value.capabilities.fixedPerformanceSupported
                )
                _uiState.update {
                    it.copy(
                        activeProfileId = null,
                        currentTweaks = refreshed ?: it.currentTweaks,
                        capabilities = refreshedCaps ?: it.capabilities,
                    )
                }
                emitReportToast(report, localizedContext().getString(R.string.snapshot_profile_name))
            }
        }
    }

    fun setBatterySaver(enabled: Boolean) = applySingleTweak {
        engine.applyBatterySaver(enabled)
    }

    fun setFixedPerformanceMode(enabled: Boolean) = applySingleTweak {
        engine.applyFixedPerformanceMode(enabled)
    }

    fun setAdaptiveBattery(enabled: Boolean) = applySingleTweak {
        engine.applyAdaptiveBattery(enabled)
    }

    fun setRefreshRate(peakHz: Float?, minHz: Float?) = applySingleTweak {
        engine.applyRefreshRate(peakHz, minHz)
    }

    fun setAnimationScale(scale: Float) = applySingleTweak {
        engine.applyAnimationScale(scale)
    }

    fun setFreezerMode(mode: FreezerMode) = applySingleTweak {
        engine.applyFreezerMode(mode)
    }

    fun setStayAwake(enabled: Boolean) = applySingleTweak {
        engine.applyStayAwake(enabled)
    }

    fun setScreenTimeout(seconds: Int) = applySingleTweak {
        engine.applyScreenTimeout(seconds)
    }

    fun setCpuGovernor(governor: String) = applySingleTweak {
        engine.applyCpuGovernor(_uiState.value.capabilities.cpuPolicies, governor)
    }

    fun setCpuMaxFreqPercent(percent: Int) = applySingleTweak {
        engine.applyCpuMaxFreqPercent(_uiState.value.capabilities.cpuPolicies, percent)
    }

    fun trimBackgroundApps() {
        runAction {
            val report = engine.trimBackgroundApps()
            emitReportToast(report)
        }
    }

    fun setAppSearchQuery(query: String) {
        _uiState.update { it.copy(appSearchQuery = query) }
    }

    fun setAppGameMode(packageName: String, mode: GameModeSetting) {
        pendingGameModeEdits += packageName
        runAction {
            try {
                val report = engine.setAppGameMode(packageName, mode)
                if (report.allSucceeded) {
                    _uiState.update { state ->
                        state.copy(
                            apps = state.apps.map {
                                if (it.packageName == packageName) it.copy(gameMode = mode) else it
                            }
                        )
                    }
                }
                emitReportToast(report)
            } finally {
                pendingGameModeEdits -= packageName
            }
        }
    }

    fun setAppStandbyBucket(packageName: String, bucket: StandbyBucket) {
        pendingAppStandbyEdits += packageName
        runAction {
            try {
                val report = engine.setAppStandbyBucket(packageName, bucket)
                if (report.allSucceeded) {
                    _uiState.update { state ->
                        state.copy(
                            apps = state.apps.map {
                                if (it.packageName == packageName) it.copy(standbyBucket = bucket) else it
                            }
                        )
                    }
                }
                emitReportToast(report)
            } finally {
                pendingAppStandbyEdits -= packageName
            }
        }
    }

    fun clearLogs() {
        shizukuManager.clearLogs()
    }

    fun setDarkTheme(enabled: Boolean) {
        repository.setDarkTheme(enabled)
        _darkTheme.value = enabled
        val ctx = localizedContext()
        _messages.trySend(
            ctx.getString(if (enabled) R.string.msg_theme_dark else R.string.msg_theme_light)
        )
    }

    fun setAutoBatterySaver(enabled: Boolean) {
        autoSaverTriggeredInCycle = false
        repository.setAutoBatterySaver(enabled)
        _autoBatterySaver.value = enabled
        val ctx = localizedContext()
        _messages.trySend(
            if (enabled) ctx.getString(R.string.msg_auto_saver_on, _autoBatteryThreshold.value)
            else ctx.getString(R.string.msg_auto_saver_off)
        )
    }

    fun setAutoBatteryThreshold(percent: Int) {
        autoSaverTriggeredInCycle = false
        val clamped = percent.coerceIn(5, 50)
        repository.setAutoBatteryThreshold(clamped)
        _autoBatteryThreshold.value = clamped
    }

    fun copyToClipboard(text: String) {
        val clipboard = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("shizu_export", text))
        showMessage(localizedContext().getString(R.string.msg_copied_clipboard))
    }

    fun showMessage(message: String) {
        _messages.trySend(message)
    }

    fun importProfilesFromJson(json: String) {
        viewModelScope.launch {
            val ctx = localizedContext()
            val (decodedCount, allProfiles) = withContext(Dispatchers.IO) {
                val decoded = PowerProfileCodec.decodeProfiles(json)
                if (decoded.isNotEmpty()) {
                    repository.saveCustomProfiles(decoded)
                    decoded.size to repository.loadAllProfiles()
                } else {
                    0 to emptyList()
                }
            }
            if (decodedCount > 0) {
                _uiState.update { it.copy(profiles = allProfiles) }
                _messages.trySend(ctx.getString(R.string.msg_imported_count, decodedCount))
            } else {
                _messages.trySend(ctx.getString(R.string.msg_import_empty))
            }
        }
    }

    fun importProfilesFromUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = localizedContext()
            runCatching {
                val json = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        readTextBounded(stream, MAX_IMPORT_BYTES)
                    }
                }
                when {
                    json == null -> _messages.trySend(ctx.getString(R.string.msg_import_read_failed))
                    json.length > MAX_IMPORT_BYTES -> _messages.trySend(ctx.getString(R.string.msg_file_too_large))
                    else -> importProfilesFromJson(json)
                }
            }.onFailure { err ->
                _messages.trySend(ctx.getString(R.string.msg_import_error, err.message ?: ""))
            }
        }
    }

    private fun readTextBounded(stream: java.io.InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) {
                return "x".repeat(maxBytes + 1)
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray().decodeToString()
    }

    private fun applySingleTweak(block: suspend () -> ApplyReport) {
        runAction {
            if (!ensureSnapshotCaptured()) {
                _messages.trySend(localizedContext().getString(R.string.msg_snapshot_failed))
                return@runAction
            }
            val report = block()
            handleCapabilitiesFeedback(report)
            withContext(Dispatchers.IO) {
                repository.setActiveProfileId(null)
            }
            val refreshed = engine.readCurrentTweaks()
            val refreshedCaps = engine.readCapabilities(
                fixedPerformanceSupported = _uiState.value.capabilities.fixedPerformanceSupported
            )
            _uiState.update { state ->
                state.copy(
                    activeProfileId = null,
                    currentTweaks = refreshed ?: state.currentTweaks,
                    capabilities = refreshedCaps ?: state.capabilities,
                    hasSnapshot = repository.hasOriginalSnapshot(),
                )
            }
            emitReportToast(report)
        }
    }

    private fun handleCapabilitiesFeedback(report: ApplyReport) {
        if (report.unsupportedDetected != null) {
            _uiState.update { state ->
                state.copy(
                    capabilities = state.capabilities.copy(fixedPerformanceSupported = false)
                )
            }
        }
    }

    private suspend fun ensureSnapshotCaptured(): Boolean {
        if (repository.hasOriginalSnapshot()) return true
        val tweaks = engine.readCurrentTweaks() ?: return false
        val isRoot = _uiState.value.shizuku.serviceUid == 0
        withContext(Dispatchers.IO) {
            repository.saveOriginalSnapshotIfAbsent(tweaks, isRootShell = isRoot)
        }
        return repository.hasOriginalSnapshot()
    }

    private fun runAction(block: suspend () -> Unit) {
        if (!_uiState.value.shizuku.isReady) {
            _messages.trySend(localizedContext().getString(R.string.msg_connect_first))
            return
        }
        viewModelScope.launch {
            withBusyIndicator {
                actionMutex.withLock {
                    if (!_uiState.value.shizuku.isReady) {
                        _messages.trySend(localizedContext().getString(R.string.msg_connect_first))
                        return@withLock
                    }
                    block()
                }
            }
        }
    }

    private suspend inline fun withBusyIndicator(crossinline block: suspend () -> Unit) {
        busyCounter++
        _uiState.update { it.copy(isBusy = true) }
        try {
            block()
        } finally {
            busyCounter = (busyCounter - 1).coerceAtLeast(0)
            _uiState.update { it.copy(isBusy = busyCounter > 0) }
        }
    }

    private fun localizedProfileName(profile: PowerProfile): String {
        val ctx = localizedContext()
        return when (profile.id) {
            "preset_eco" -> ctx.getString(R.string.preset_eco_name)
            "preset_balanced" -> ctx.getString(R.string.preset_balanced_name)
            "preset_performance" -> ctx.getString(R.string.preset_perf_name)
            "preset_gaming" -> ctx.getString(R.string.preset_gaming_name)
            else -> profile.name
        }
    }

    private fun emitReportToast(report: ApplyReport, overrideName: String? = null) {
        val ctx = localizedContext()
        val label = overrideName ?: when (report.actionKind) {
            EngineActionKind.PROFILE -> report.profileName
            EngineActionKind.BATTERY_SAVER -> ctx.getString(R.string.action_name_battery_saver)
            EngineActionKind.FIXED_PERFORMANCE -> ctx.getString(R.string.action_name_fixed_perf)
            EngineActionKind.ADAPTIVE_BATTERY -> ctx.getString(R.string.action_name_adaptive_battery)
            EngineActionKind.REFRESH_RATE -> ctx.getString(R.string.action_name_refresh_rate)
            EngineActionKind.ANIMATION_SCALE -> ctx.getString(R.string.action_name_anim_scale)
            EngineActionKind.FREEZER_MODE -> ctx.getString(R.string.action_name_freezer)
            EngineActionKind.STAY_AWAKE -> ctx.getString(R.string.action_name_stay_awake)
            EngineActionKind.SCREEN_TIMEOUT -> ctx.getString(R.string.action_name_screen_timeout)
            EngineActionKind.CPU_GOVERNOR -> ctx.getString(R.string.action_name_cpu_gov, report.actionArg.orEmpty())
            EngineActionKind.CPU_MAX_FREQ -> ctx.getString(R.string.action_name_cpu_clock, report.actionArg.orEmpty())
            EngineActionKind.TRIM_BACKGROUND -> ctx.getString(R.string.action_name_trim_bg)
            EngineActionKind.GAME_MODE -> ctx.getString(R.string.action_name_game_mode, report.actionArg.orEmpty())
            EngineActionKind.APP_STANDBY -> ctx.getString(R.string.action_name_standby, report.actionArg.orEmpty())
        }

        if (report.allSucceeded) {
            _messages.trySend(
                ctx.getString(
                    R.string.msg_report_ok,
                    label,
                    report.succeededCommands,
                    report.totalCommands,
                )
            )
        } else {
            val firstError = report.results.firstOrNull { !it.isSuccess }?.let { res ->
                res.stderr.ifBlank { res.stdout }.lines().firstOrNull().orEmpty()
            }?.ifBlank { ctx.getString(R.string.msg_nonzero_exit) }
                ?: ctx.getString(R.string.msg_nonzero_exit)
            _messages.trySend(
                ctx.getString(
                    R.string.msg_report_partial,
                    label,
                    report.succeededCommands,
                    report.totalCommands,
                    firstError,
                )
            )
        }
    }

    private fun loadInstalledApps() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingApps = it.apps.isEmpty()) }
            val loaded = withContext(Dispatchers.IO) {
                val pm = getApplication<Application>().packageManager
                val selfPkg = getApplication<Application>().packageName
                val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledApplications(0)
                }

                val existingMap = _uiState.value.apps.associateBy { it.packageName }
                packages.asSequence()
                    .filter { info ->
                        (info.flags and ApplicationInfo.FLAG_SYSTEM) == 0 &&
                            (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0 &&
                            info.packageName != selfPkg &&
                            pm.getLaunchIntentForPackage(info.packageName) != null
                    }
                    .map { info ->
                        val existing = existingMap[info.packageName]
                        val isGame = info.category == ApplicationInfo.CATEGORY_GAME
                        AppPowerItem(
                            packageName = info.packageName,
                            label = pm.getApplicationLabel(info).toString(),
                            isGame = isGame,
                            gameMode = existing?.gameMode ?: GameModeSetting.STANDARD,
                            standbyBucket = existing?.standbyBucket ?: StandbyBucket.WORKING_SET,
                        )
                    }
                    .sortedWith(compareByDescending<AppPowerItem> { it.isGame }.thenBy { it.label.lowercase() })
                    .toList()
            }
            _uiState.update { it.copy(apps = loaded, isLoadingApps = false) }
            appsLoaded.value = true
            if (_uiState.value.shizuku.isReady) {
                refreshAppStatesInternal()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        shizukuManager.destroy()
    }

    companion object {
        private const val TELEMETRY_POLL_MS = 3_000L
        private const val AUTO_SAVER_HYSTERESIS_PCT = 3
        private const val MAX_IMPORT_BYTES = 1_048_576
    }
}
