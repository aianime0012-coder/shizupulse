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

data class ApplyReport(
    val profileName: String,
    val totalCommands: Int,
    val succeededCommands: Int,
    val results: List<ShellResult>,
    val unsupportedDetected: String? = null,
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

    suspend fun readCapabilities(fixedPerformanceSupported: Boolean = true): DeviceCapabilities? {
        val res = executor.runQuiet(TweakCommandBuilder.readCapabilitiesBatchCommand())
        if (!res.isSuccess && res.stdout.isBlank()) return null
        return TweakCommandBuilder.parseCapabilities(res.stdout, fixedPerformanceSupported)
    }

    suspend fun readAppStandbyBuckets(packageNames: List<String>): Map<String, StandbyBucket> {
        val cmd = TweakCommandBuilder.readAppStandbyBucketsBatchCommand(packageNames)
        if (cmd.isBlank()) return emptyMap()
        val res = executor.runQuiet(cmd)
        if (res.stdout.isBlank()) return emptyMap()
        return TweakCommandBuilder.parseAppStandbyBuckets(res.stdout)
    }

    suspend fun applyProfile(
        profile: PowerProfile,
        capabilities: DeviceCapabilities = DeviceCapabilities(),
        isRootShell: Boolean = false,
    ): ApplyReport {
        val commands = TweakCommandBuilder.commandsForProfile(
            profile = profile,
            sdkInt = sdkInt,
            capabilities = capabilities,
            isRootShell = isRootShell,
        )
        return runBatch(profile.name, commands)
    }

    suspend fun applyBatterySaver(enabled: Boolean): ApplyReport =
        runBatch("Battery Saver", TweakCommandBuilder.setBatterySaverCommands(enabled))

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
            )
        }
        return runBatch(
            "Fixed Performance Mode",
            listOf(TweakCommandBuilder.setFixedPerformanceModeCommand(enabled)),
        )
    }

    suspend fun applyAdaptiveBattery(enabled: Boolean): ApplyReport =
        runBatch("Adaptive Battery", listOf(TweakCommandBuilder.setAdaptiveBatteryCommand(enabled)))

    suspend fun applyRefreshRate(peakHz: Float?, minHz: Float?): ApplyReport =
        runBatch(
            "Display Refresh Rate",
            listOf(
                TweakCommandBuilder.setPeakRefreshRateCommand(peakHz),
                TweakCommandBuilder.setMinRefreshRateCommand(minHz),
            ),
        )

    suspend fun applyAnimationScale(scale: Float): ApplyReport =
        runBatch("Animation Scale", TweakCommandBuilder.setAnimationScaleCommands(scale))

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
            )
        }
        return runBatch(
            "Cached Apps Freezer",
            listOf(TweakCommandBuilder.setFreezerModeCommand(mode)),
        )
    }

    suspend fun applyStayAwake(enabled: Boolean): ApplyReport =
        runBatch("Stay Awake", listOf(TweakCommandBuilder.setStayAwakeCommand(enabled)))

    suspend fun applyScreenTimeout(seconds: Int): ApplyReport =
        runBatch("Screen Timeout", listOf(TweakCommandBuilder.setScreenTimeoutCommand(seconds)))

    suspend fun applyCpuGovernor(policies: List<CpuPolicy>, governor: String): ApplyReport =
        runBatch("CPU Governor ($governor)", TweakCommandBuilder.setCpuGovernorCommands(policies, governor))

    suspend fun applyCpuMaxFreqPercent(policies: List<CpuPolicy>, percent: Int): ApplyReport =
        runBatch("CPU Max Clock ($percent%)", TweakCommandBuilder.setCpuMaxFreqPercentCommands(policies, percent))

    suspend fun trimBackgroundApps(): ApplyReport =
        runBatch("Trim Background Apps", listOf(TweakCommandBuilder.trimBackgroundAppsCommand()))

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
            )
        }
        return runBatch(
            "Game Mode ($packageName)",
            listOf(TweakCommandBuilder.setAppGameModeCommand(packageName, mode)),
        )
    }

    suspend fun setAppStandbyBucket(packageName: String, bucket: StandbyBucket): ApplyReport {
        val allowBg = bucket == StandbyBucket.ACTIVE || bucket == StandbyBucket.WORKING_SET
        val cmds = buildList {
            add(TweakCommandBuilder.setAppStandbyBucketCommand(packageName, bucket))
            addAll(TweakCommandBuilder.setAppBackgroundOpCommand(packageName, allow = allowBg))
        }
        return runBatch("App Standby ($packageName)", cmds)
    }

    private suspend fun runBatch(label: String, commands: List<String>): ApplyReport {
        var unsupported: String? = null
        val results = commands.map { cmd ->
            val raw = executor.run(cmd)
            val combined = "${raw.stdout}\n${raw.stderr}"
            if (combined.contains("Power HAL AIDL is not implemented", ignoreCase = true)) {
                unsupported = "Power HAL AIDL is not implemented on this device"
            }
            val logicalFailure = raw.isSuccess && (
                combined.contains("not supported by", ignoreCase = true) ||
                    combined.contains("Failed to set", ignoreCase = true)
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
        )
    }
}
