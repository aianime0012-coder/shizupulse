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
import com.shizu.power.data.PowerProfileCodec
import com.shizu.power.data.ProfileRepository
import com.shizu.power.engine.ApplyReport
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class ShizuUiState(
    val shizuku: ShizukuConnectionState = ShizukuConnectionState(),
    val profiles: List<PowerProfile> = emptyList(),
    val activeProfileId: String? = null,
    val hasSnapshot: Boolean = false,
    val telemetry: DeviceTelemetry? = null,
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val currentTweaks: CurrentDeviceTweaks = CurrentDeviceTweaks(),
    val isBusy: Boolean = false,
    val apps: List<AppPowerItem> = emptyList(),
    val appSearchQuery: String = "",
    val logs: List<CommandLogEntry> = emptyList(),
)

class ShizuViewModel(application: Application) : AndroidViewModel(application) {

    private val shizukuManager = ShizukuManager(application.applicationContext)
    private val engine = ShizuEngine(shizukuManager)
    val repository = ProfileRepository(application.applicationContext)

    private val _uiState = MutableStateFlow(
        ShizuUiState(
            profiles = repository.loadAllProfiles(),
            activeProfileId = repository.getActiveProfileId(),
            hasSnapshot = repository.hasOriginalSnapshot(),
        )
    )
    val uiState: StateFlow<ShizuUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _darkTheme = MutableStateFlow(repository.getDarkTheme())
    val darkTheme: StateFlow<Boolean> = _darkTheme.asStateFlow()

    private val _autoBatterySaver = MutableStateFlow(repository.getAutoBatterySaver())
    val autoBatterySaver: StateFlow<Boolean> = _autoBatterySaver.asStateFlow()

    private val _autoBatteryThreshold = MutableStateFlow(repository.getAutoBatteryThreshold())
    val autoBatteryThreshold: StateFlow<Int> = _autoBatteryThreshold.asStateFlow()

    init {
        viewModelScope.launch {
            shizukuManager.state.collectLatest { conn ->
                _uiState.update { it.copy(shizuku = conn) }
                if (conn.isReady) {
                    refreshDeviceState()
                    refreshAppBuckets()
                    while (isActive) {
                        delay(3_000L)
                        refreshTelemetryOnly()
                    }
                }
            }
        }

        viewModelScope.launch {
            shizukuManager.logs.collect { entries ->
                _uiState.update { it.copy(logs = entries) }
            }
        }

        viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val level = state.telemetry?.batteryLevel
                if (state.shizuku.isReady &&
                    _autoBatterySaver.value &&
                    level != null &&
                    level in 1.._autoBatteryThreshold.value &&
                    state.activeProfileId != PresetProfiles.ECO_WHISPER.id
                ) {
                    applyProfile(PresetProfiles.ECO_WHISPER)
                }
                delay(60_000L)
            }
        }

        loadInstalledApps()
    }

    fun refreshShizuku() {
        shizukuManager.refreshStatus()
    }

    fun requestShizukuPermission() {
        shizukuManager.requestPermission()
    }

    fun openShizukuApp() {
        val ctx = getApplication<Application>()
        val intent = ctx.packageManager.getLaunchIntentForPackage(ShizukuManager.SHIZUKU_PACKAGE)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        } else {
            _messages.tryEmit("Shizuku is not installed on this device.")
        }
    }

    fun refreshDeviceState() {
        viewModelScope.launch {
            val fixedPerfSupported = _uiState.value.capabilities.fixedPerformanceSupported
            val telemetry = engine.readTelemetry()
            val tweaks = engine.readCurrentTweaks()
            val caps = engine.readCapabilities(fixedPerformanceSupported = fixedPerfSupported)
            if (tweaks != null) {
                repository.saveOriginalSnapshotIfAbsent(tweaks)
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
    }

    private suspend fun refreshTelemetryOnly() {
        val telemetry = engine.readTelemetry() ?: return
        _uiState.update { it.copy(telemetry = telemetry) }
    }

    private fun refreshAppBuckets() {
        viewModelScope.launch {
            val pkgs = _uiState.value.apps.map { it.packageName }
            if (pkgs.isEmpty()) return@launch
            val buckets = engine.readAppStandbyBuckets(pkgs)
            if (buckets.isEmpty()) return@launch
            _uiState.update { state ->
                state.copy(
                    apps = state.apps.map { app ->
                        val bucket = buckets[app.packageName]
                        if (bucket != null) app.copy(standbyBucket = bucket) else app
                    }
                )
            }
        }
    }

    fun applyProfile(profile: PowerProfile) {
        runAction {
            ensureSnapshotCaptured()
            val caps = _uiState.value.capabilities
            val isRoot = _uiState.value.shizuku.serviceUid == 0
            val report = engine.applyProfile(profile, capabilities = caps, isRootShell = isRoot)
            handleCapabilitiesFeedback(report)
            repository.setActiveProfileId(profile.id)
            val refreshed = engine.readCurrentTweaks()
            val refreshedCaps = engine.readCapabilities(
                fixedPerformanceSupported = _uiState.value.capabilities.fixedPerformanceSupported
            )
            _uiState.update { state ->
                state.copy(
                    activeProfileId = profile.id,
                    currentTweaks = refreshed ?: state.currentTweaks,
                    capabilities = refreshedCaps ?: state.capabilities,
                    hasSnapshot = repository.hasOriginalSnapshot(),
                )
            }
            emitReportToast(report)
        }
    }

    fun saveCurrentAsCustomProfile(name: String, subtitle: String, accentHex: Long) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            _messages.tryEmit("Profile name cannot be empty.")
            return
        }
        val profile = _uiState.value.currentTweaks.toProfile(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = trimmed,
            subtitle = subtitle.ifBlank { "Custom Shizu power profile" },
            accentHex = accentHex,
        )
        repository.saveCustomProfile(profile)
        repository.setActiveProfileId(profile.id)
        _uiState.update {
            it.copy(
                profiles = repository.loadAllProfiles(),
                activeProfileId = profile.id,
            )
        }
        _messages.tryEmit("Saved custom profile '${profile.name}'.")
    }

    fun deleteCustomProfile(id: String) {
        repository.deleteCustomProfile(id)
        _uiState.update {
            it.copy(
                profiles = repository.loadAllProfiles(),
                activeProfileId = repository.getActiveProfileId(),
            )
        }
        _messages.tryEmit("Profile removed.")
    }

    fun clearAllCustomProfiles() {
        val customIds = _uiState.value.profiles.filter { !it.isBuiltIn }.map { it.id }
        customIds.forEach { repository.deleteCustomProfile(it) }
        _uiState.update {
            it.copy(
                profiles = repository.loadAllProfiles(),
                activeProfileId = repository.getActiveProfileId(),
            )
        }
        _messages.tryEmit("All custom profiles deleted.")
    }

    fun restoreOriginalSnapshot() {
        val snapshot = repository.loadOriginalSnapshot()
        if (snapshot == null) {
            _messages.tryEmit("No original snapshot captured yet.")
            return
        }
        runAction {
            val report = engine.applyProfile(
                profile = snapshot,
                capabilities = _uiState.value.capabilities,
                isRootShell = _uiState.value.shizuku.serviceUid == 0,
            )
            handleCapabilitiesFeedback(report)
            repository.setActiveProfileId(null)
            val refreshed = engine.readCurrentTweaks()
            _uiState.update {
                it.copy(
                    activeProfileId = null,
                    currentTweaks = refreshed ?: it.currentTweaks,
                )
            }
            emitReportToast(report)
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
        runAction {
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
        }
    }

    fun setAppStandbyBucket(packageName: String, bucket: StandbyBucket) {
        runAction {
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
        }
    }

    fun clearLogs() {
        shizukuManager.clearLogs()
    }

    fun setDarkTheme(enabled: Boolean) {
        repository.setDarkTheme(enabled)
        _darkTheme.value = enabled
        _messages.tryEmit(if (enabled) "Dark theme enabled" else "Light theme enabled")
    }

    fun setAutoBatterySaver(enabled: Boolean) {
        repository.setAutoBatterySaver(enabled)
        _autoBatterySaver.value = enabled
        _messages.tryEmit(
            if (enabled) "Auto Battery Saver enabled (≤ ${_autoBatteryThreshold.value}%)"
            else "Auto Battery Saver disabled"
        )
    }

    fun setAutoBatteryThreshold(percent: Int) {
        val clamped = percent.coerceIn(5, 50)
        repository.setAutoBatteryThreshold(clamped)
        _autoBatteryThreshold.value = clamped
    }

    fun copyToClipboard(text: String) {
        val clipboard = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("shizu_export", text))
        showMessage("Exported JSON copied to clipboard")
    }

    fun showMessage(message: String) {
        _messages.tryEmit(message)
    }

    fun importProfilesFromJson(json: String) {
        val decoded = PowerProfileCodec.decodeProfiles(json)
        if (decoded.isNotEmpty()) {
            decoded.forEach { repository.saveCustomProfile(it) }
            _uiState.update { it.copy(profiles = repository.loadAllProfiles()) }
            _messages.tryEmit("Imported ${decoded.size} profile(s)")
        } else {
            _messages.tryEmit("No valid profiles found in JSON")
        }
    }

    fun importProfilesFromUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val json = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes().decodeToString()
                    }
                }
                if (json == null) {
                    _messages.tryEmit("Failed to read selected file")
                } else {
                    importProfilesFromJson(json)
                }
            }.onFailure { err ->
                _messages.tryEmit("Import failed: ${err.message}")
            }
        }
    }

    private fun applySingleTweak(block: suspend () -> ApplyReport) {
        runAction {
            ensureSnapshotCaptured()
            val report = block()
            handleCapabilitiesFeedback(report)
            repository.setActiveProfileId(null)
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

    private suspend fun ensureSnapshotCaptured() {
        if (!repository.hasOriginalSnapshot()) {
            engine.readCurrentTweaks()?.let { repository.saveOriginalSnapshotIfAbsent(it) }
        }
    }

    private fun runAction(block: suspend () -> Unit) {
        if (!_uiState.value.shizuku.isReady) {
            _messages.tryEmit("Connect and authorize Shizuku first.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                block()
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun emitReportToast(report: ApplyReport) {
        if (report.allSucceeded) {
            _messages.tryEmit("${report.profileName}: applied (${report.succeededCommands}/${report.totalCommands})")
        } else {
            val firstError = report.results.firstOrNull { !it.isSuccess }?.let { res ->
                res.stderr.ifBlank { res.stdout }.lines().firstOrNull().orEmpty()
            }?.ifBlank { "Some commands returned non-zero exit code" }
                ?: "Partial failure"
            _messages.tryEmit(
                "${report.profileName}: ${report.succeededCommands}/${report.totalCommands} ok · $firstError"
            )
        }
    }

    private fun loadInstalledApps() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val pm = getApplication<Application>().packageManager
                val selfPkg = getApplication<Application>().packageName
                val packages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getInstalledApplications(0)
                }

                packages.asSequence()
                    .filter { info ->
                        (info.flags and ApplicationInfo.FLAG_SYSTEM) == 0 &&
                            (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0 &&
                            info.packageName != selfPkg &&
                            pm.getLaunchIntentForPackage(info.packageName) != null
                    }
                    .map { info ->
                        val isGame = info.category == ApplicationInfo.CATEGORY_GAME
                        AppPowerItem(
                            packageName = info.packageName,
                            label = pm.getApplicationLabel(info).toString(),
                            isGame = isGame,
                        )
                    }
                    .sortedWith(compareByDescending<AppPowerItem> { it.isGame }.thenBy { it.label.lowercase() })
                    .toList()
            }
            _uiState.update { it.copy(apps = loaded) }
            if (_uiState.value.shizuku.isReady) {
                refreshAppBuckets()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        shizukuManager.destroy()
    }
}
