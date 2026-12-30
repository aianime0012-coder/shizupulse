package com.shizu.power.engine

import android.os.Build
import com.shizu.power.model.CpuPolicy
import com.shizu.power.model.CurrentDeviceTweaks
import com.shizu.power.model.DeviceCapabilities
import com.shizu.power.model.DeviceTelemetry
import com.shizu.power.model.FreezerMode
import com.shizu.power.model.GameModeSetting
import com.shizu.power.model.PowerProfile
import com.shizu.power.model.StandbyBucket
import com.shizu.power.shizuku.ShellExecutor
import com.shizu.power.shizuku.ShellResult

enum class EngineActionKind {
    PROFILE,
    BATTERY_SAVER,
    FIXED_PERFORMANCE,
    ADAPTIVE_BATTERY,
    REFRESH_RATE,
    ANIMATION_SCALE,
    FREEZER_MODE,
    STAY_AWAKE,
    SCREEN_TIMEOUT,
    CPU_GOVERNOR,
    CPU_MAX_FREQ,
    TRIM_BACKGROUND,
    GAME_MODE,
    APP_STANDBY,
}

data class ApplyReport(
    val profileName: String,
    val totalCommands: Int,
    val succeededCommands: Int,
    val results: List<ShellResult>,
    val unsupportedDetected: String? = null,
    val actionKind: EngineActionKind = EngineActionKind.PROFILE,
    val actionArg: String? = null,
) {
    val allSucceeded: Boolean get() = totalCommands > 0 && succeededCommands == totalCommands
}

class ShizuEngine(
    private val executor: ShellExecutor,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
    private val androidVersion: String = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
) {
    suspend fun readTelemetry(): DeviceTelemetry? {
        val res = executor.runQuiet(TweakCommandBuilder.readTelemetryBatchCommand())
        if (!res.isSuccess && res.stdout.isBlank()) return null
        return TweakCommandBuilder.parseTelemetry(
            output = res.stdout,
            deviceModel = deviceModel,
            androidVersion = androidVersion,
        )
    }

    suspend fun readCurrentTweaks(): CurrentDeviceTweaks? {
        val res = executor.runQuiet(TweakCommandBuilder.readCurrentSettingsBatchCommand())
        if (!res.isSuccess && res.stdout.isBlank()) return null
        return TweakCommandBuilder.parseCurrentSettings(res.stdout)
    }

    suspend fun readCapabilities(fixedPerformanceSupported: Boolean = sdkInt >= 30): DeviceCapabilities? {
        val res = executor.runQuiet(TweakCommandBuilder.readCapabilitiesBatchCommand())
        if (!res.isSuccess && res.stdout.isBlank()) return null
        return TweakCommandBuilder.parseCapabilities(
            res.stdout,
            fixedPerformanceSupported = fixedPerformanceSupported && sdkInt >= 30,
        )
    }

    suspend fun readAppStandbyBuckets(packageNames: List<String>): Map<String, StandbyBucket> {
        if (sdkInt < 28 || packageNames.isEmpty()) return emptyMap()
        val allRes = executor.runQuiet(TweakCommandBuilder.readAllStandbyBucketsCommand())
        if (allRes.stdout.isNotBlank()) {
            val parsed = TweakCommandBuilder.parseAppStandbyBuckets(allRes.stdout)
            if (parsed.isNotEmpty()) return parsed
        }
        val merged = mutableMapOf<String, StandbyBucket>()
        packageNames.chunked(25).forEach { chunk ->
            val cmd = TweakCommandBuilder.readAppStandbyBucketsBatchCommand(chunk)
            if (cmd.isNotBlank()) {
                val res = executor.runQuiet(cmd)
                if (res.stdout.isNotBlank()) {
                    merged.putAll(TweakCommandBuilder.parseAppStandbyBuckets(res.stdout))
                }
            }
        }
        return merged
    }

    suspend fun readAppGameModes(gamePackages: List<String>): Map<String, GameModeSetting> {
        if (sdkInt < 31 || gamePackages.isEmpty()) return emptyMap()
        val res = executor.runQuiet(TweakCommandBuilder.readAppGameModesCommand())
        if (res.stdout.isBlank()) return emptyMap()
        return TweakCommandBuilder.parseAppGameModes(res.stdout, gamePackages.toSet())
    }

    suspend fun applyProfile(
        profile: PowerProfile,
        capabilities: DeviceCapabilities = DeviceCapabilities(fixedPerformanceSupported = sdkInt >= 30),
        isRootShell: Boolean = false,
    ): ApplyReport {
        val commands = TweakCommandBuilder.commandsForProfile(
            profile = profile,
            sdkInt = sdkInt,
            capabilities = capabilities,
            isRootShell = isRootShell,
        )
        return runBatch(profile.name, commands, EngineActionKind.PROFILE)
    }

    suspend fun applyBatterySaver(enabled: Boolean): ApplyReport =
        runBatch("Battery Saver", TweakCommandBuilder.setBatterySaverCommands(enabled), EngineActionKind.BATTERY_SAVER)

    suspend fun applyFixedPerformanceMode(enabled: Boolean): ApplyReport {
        if (sdkInt < 30) {
            return ApplyReport(
                profileName = "Fixed Performance Mode",
                totalCommands = 1,
                succeededCommands = 0,
                results = listOf(
                    ShellResult(
                        command = "cmd power set-fixed-performance-mode-enabled $enabled",
                        exitCode = -1,
                        stdout = "",
                        stderr = "Requires Android 11 (API 30) or higher.",
                    )
                ),
                actionKind = EngineActionKind.FIXED_PERFORMANCE,
            )
        }
        return runBatch(
            "Fixed Performance Mode",
            listOf(TweakCommandBuilder.setFixedPerformanceModeCommand(enabled)),
            EngineActionKind.FIXED_PERFORMANCE,
        )
    }

    suspend fun applyAdaptiveBattery(enabled: Boolean): ApplyReport =
        runBatch(
            "Adaptive Battery",
            listOf(TweakCommandBuilder.setAdaptiveBatteryCommand(enabled)),
            EngineActionKind.ADAPTIVE_BATTERY,
        )

    suspend fun applyRefreshRate(peakHz: Float?, minHz: Float?): ApplyReport =
        runBatch(
            "Display Refresh Rate",
            listOf(
                TweakCommandBuilder.setPeakRefreshRateCommand(peakHz),
                TweakCommandBuilder.setMinRefreshRateCommand(minHz),
            ),
            EngineActionKind.REFRESH_RATE,
        )

    suspend fun applyAnimationScale(scale: Float): ApplyReport =
        runBatch("Animation Scale", TweakCommandBuilder.setAnimationScaleCommands(scale), EngineActionKind.ANIMATION_SCALE)

    suspend fun applyFreezerMode(mode: FreezerMode): ApplyReport {
        if (sdkInt < 31) {
            return ApplyReport(
                profileName = "Cached Apps Freezer",
                totalCommands = 1,
                succeededCommands = 0,
                results = listOf(
                    ShellResult(
                        command = TweakCommandBuilder.setFreezerModeCommand(mode),
                        exitCode = -1,
                        stdout = "",
                        stderr = "Requires Android 12 (API 31) or higher.",
                    )
                ),
                actionKind = EngineActionKind.FREEZER_MODE,
            )
        }
        return runBatch(
            "Cached Apps Freezer",
            listOf(TweakCommandBuilder.setFreezerModeCommand(mode)),
            EngineActionKind.FREEZER_MODE,
        )
    }

    suspend fun applyStayAwake(enabled: Boolean): ApplyReport =
        runBatch("Stay Awake", listOf(TweakCommandBuilder.setStayAwakeCommand(enabled)), EngineActionKind.STAY_AWAKE)

    suspend fun applyScreenTimeout(seconds: Int): ApplyReport =
        runBatch("Screen Timeout", listOf(TweakCommandBuilder.setScreenTimeoutCommand(seconds)), EngineActionKind.SCREEN_TIMEOUT)

    suspend fun applyCpuGovernor(policies: List<CpuPolicy>, governor: String): ApplyReport =
        runBatch("CPU Governor ($governor)", TweakCommandBuilder.setCpuGovernorCommands(policies, governor), EngineActionKind.CPU_GOVERNOR, governor)

    suspend fun applyCpuMaxFreqPercent(policies: List<CpuPolicy>, percent: Int): ApplyReport =
        runBatch("CPU Max Clock ($percent%)", TweakCommandBuilder.setCpuMaxFreqPercentCommands(policies, percent), EngineActionKind.CPU_MAX_FREQ, "$percent%")

    suspend fun trimBackgroundApps(): ApplyReport =
        runBatch("Trim Background Apps", listOf(TweakCommandBuilder.trimBackgroundAppsCommand()), EngineActionKind.TRIM_BACKGROUND)

    suspend fun setAppGameMode(packageName: String, mode: GameModeSetting): ApplyReport {
        if (sdkInt < 31) {
            return ApplyReport(
                profileName = "Game Mode",
                totalCommands = 1,
                succeededCommands = 0,
                results = listOf(
                    ShellResult(
                        command = "cmd game mode",
                        exitCode = -1,
                        stdout = "",
                        stderr = "Game Mode CLI requires Android 12 (API 31)+.",
                    )
                ),
                actionKind = EngineActionKind.GAME_MODE,
                actionArg = packageName,
            )
        }
        return runBatch(
            "Game Mode ($packageName)",
            listOf(TweakCommandBuilder.setAppGameModeCommand(packageName, mode)),
            EngineActionKind.GAME_MODE,
            packageName,
        )
    }

    suspend fun setAppStandbyBucket(packageName: String, bucket: StandbyBucket): ApplyReport {
        if (sdkInt < 28) {
            return ApplyReport(
                profileName = "App Standby ($packageName)",
                totalCommands = 1,
                succeededCommands = 0,
                results = listOf(
                    ShellResult(
                        command = "am set-standby-bucket",
                        exitCode = -1,
                        stdout = "",
                        stderr = "App Standby Buckets require Android 9 (API 28)+.",
                    )
                ),
                actionKind = EngineActionKind.APP_STANDBY,
                actionArg = packageName,
            )
        }
        val effectiveBucket = if (bucket == StandbyBucket.RESTRICTED && sdkInt < 31) {
            StandbyBucket.RARE
        } else {
            bucket
        }
        val cmds = buildList {
            add(TweakCommandBuilder.setAppStandbyBucketCommand(packageName, effectiveBucket))
            when (effectiveBucket) {
                StandbyBucket.ACTIVE, StandbyBucket.WORKING_SET ->
                    addAll(TweakCommandBuilder.setAppBackgroundOpCommand(packageName, allow = true))
                StandbyBucket.RARE, StandbyBucket.RESTRICTED ->
                    addAll(TweakCommandBuilder.setAppBackgroundOpCommand(packageName, allow = false))
                StandbyBucket.FREQUENT -> Unit
            }
        }
        return runBatch("App Standby ($packageName)", cmds, EngineActionKind.APP_STANDBY, packageName)
    }

    private suspend fun runBatch(
        label: String,
        commands: List<String>,
        actionKind: EngineActionKind = EngineActionKind.PROFILE,
        actionArg: String? = null,
    ): ApplyReport {
        var unsupported: String? = null
        val results = commands.map { cmd ->
            val raw = executor.run(cmd)
            val combined = "${raw.stdout}\n${raw.stderr}"
            if (combined.contains("Power HAL AIDL is not implemented", ignoreCase = true)) {
                unsupported = "Power HAL AIDL is not implemented on this device"
            }
            val logicalFailure = raw.isSuccess && (
                combined.contains("not supported by", ignoreCase = true) ||
                    combined.contains("Failed to set", ignoreCase = true) ||
                    combined.contains("SecurityException", ignoreCase = true) ||
                    combined.contains("Permission denial", ignoreCase = true) ||
                    combined.contains("Unknown command", ignoreCase = true) ||
                    combined.contains("IllegalArgumentException", ignoreCase = true) ||
                    combined.contains("Can't find service", ignoreCase = true)
                )
            if (logicalFailure) {
                raw.copy(
                    exitCode = 1,
                    stderr = raw.stderr.ifBlank { raw.stdout.lines().firstOrNull().orEmpty() },
                )
            } else {
                raw
            }
        }
        val okCount = results.count { it.isSuccess }
        return ApplyReport(
            profileName = label,
            totalCommands = results.size,
            succeededCommands = okCount,
            results = results,
            unsupportedDetected = unsupported,
            actionKind = actionKind,
            actionArg = actionArg,
        )
    }
}
