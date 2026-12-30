package com.shizu.power

import com.shizu.power.engine.ShizuEngine
import com.shizu.power.engine.TweakCommandBuilder
import com.shizu.power.model.ChargeSource
import com.shizu.power.model.CpuPolicy
import com.shizu.power.model.DeviceCapabilities
import com.shizu.power.model.FreezerMode
import com.shizu.power.model.GameModeSetting
import com.shizu.power.model.PresetProfiles
import com.shizu.power.model.StandbyBucket
import com.shizu.power.model.ThermalStatus
import com.shizu.power.shizuku.ShellExecutor
import com.shizu.power.shizuku.ShellResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TweakCommandBuilderTest {

    @Test
    fun `commandsForProfile builds expected commands and clamps refresh rate to panel max`() {
        val caps60Hz = DeviceCapabilities(
            supportedRefreshRatesHz = listOf(60),
            fixedPerformanceSupported = false,
            cpuPolicies = listOf(
                CpuPolicy(
                    name = "policy0",
                    affectedCpus = "0 1 2 3",
                    currentGovernor = "schedutil",
                    availableGovernors = listOf("powersave", "performance", "schedutil"),
                    minFreqKhz = 300000,
                    maxFreqKhz = 1766400,
                    currentMaxFreqKhz = 1766400,
                    availableFreqsKhz = listOf(300000, 902400, 1324800, 1766400),
                )
            ),
        )
        val cmds = TweakCommandBuilder.commandsForProfile(
            profile = PresetProfiles.TURBO_GAMING,
            sdkInt = 35,
            capabilities = caps60Hz,
            isRootShell = true,
        )
        assertTrue(cmds.contains("cmd power set-mode 0"))
        assertFalse(cmds.any { it.contains("set-fixed-performance-mode-enabled") })
        assertTrue(cmds.contains("settings put system peak_refresh_rate 60"))
        assertTrue(cmds.contains("settings put system min_refresh_rate 60"))
        assertTrue(cmds.contains("echo performance > /sys/devices/system/cpu/cpufreq/policy0/scaling_governor"))
        assertTrue(cmds.contains("echo 1766400 > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq"))
        assertTrue(cmds.contains("am kill-all"))
    }

    @Test
    fun `commandsForProfile omits API 30 and 31 commands on older Android 10`() {
        val cmds = TweakCommandBuilder.commandsForProfile(PresetProfiles.ECO_WHISPER, sdkInt = 29)
        assertFalse(cmds.any { it.contains("set-fixed-performance-mode-enabled") })
        assertFalse(cmds.any { it.contains("cached_apps_freezer") })
        assertTrue(cmds.contains("settings delete system min_refresh_rate"))
        assertTrue(cmds.contains("settings put system peak_refresh_rate 60"))
    }

    @Test
    fun `isValidPackageName rejects shell metacharacters`() {
        assertTrue(TweakCommandBuilder.isValidPackageName("com.example.game_1"))
        assertFalse(TweakCommandBuilder.isValidPackageName("com.example; rm -rf /"))
        assertFalse(TweakCommandBuilder.isValidPackageName("com.example && id"))
        assertFalse(TweakCommandBuilder.isValidPackageName("singleword"))
    }

    @Test
    fun `parseCapabilities parses display fps and cpufreq policies`() {
        val raw = """
            ===FPS===
            fps=60.000004
            fps=120.0
            ===CPUPOLICY===
            POLICY=policy0
            CPUS=0 1 2 3
            GOV=schedutil
            GOVS=powersave performance schedutil
            MIN=300000
            MAX=1766400
            CURMAX=1324800
            FREQS=300000 825600 1324800 1766400
        """.trimIndent()

        val caps = TweakCommandBuilder.parseCapabilities(raw)
        assertEquals(listOf(60, 120), caps.supportedRefreshRatesHz)
        assertEquals(1, caps.cpuPolicies.size)
        assertEquals("policy0", caps.cpuPolicies[0].name)
        assertEquals(75, caps.cpuPolicies[0].maxFreqPercent)
        assertEquals(1324800, TweakCommandBuilder.pickClosestFreqKhz(caps.cpuPolicies[0], 75))
    }

    @Test
    fun `parseAppStandbyBuckets maps numeric standby codes`() {
        val raw = """
            com.pubg.imobile=5
            com.example.chat=10
            com.example.social=30
            com.example.unused=45
        """.trimIndent()

        val parsed = TweakCommandBuilder.parseAppStandbyBuckets(raw)
        assertEquals(StandbyBucket.ACTIVE, parsed["com.pubg.imobile"])
        assertEquals(StandbyBucket.ACTIVE, parsed["com.example.chat"])
        assertEquals(StandbyBucket.FREQUENT, parsed["com.example.social"])
        assertEquals(StandbyBucket.RESTRICTED, parsed["com.example.unused"])
    }

    @Test
    fun `parseCurrentSettings parses settings get batch output`() {
        val raw = """
            low_power=1
            adaptive_battery=0
            peak_hz=60.0
            min_hz=null
            win_anim=0.5
            trans_anim=0.5
            anim_dur=0.5
            freezer=enabled
            stay_awake=7
            timeout=30000
            fixed_perf=mFixedPerformanceModeEnabled=true
            gov=schedutil
            p0_cur=1324800
            p0_max=1766400
        """.trimIndent()

        val parsed = TweakCommandBuilder.parseCurrentSettings(raw)
        assertTrue(parsed.batterySaverEnabled)
        assertFalse(parsed.adaptiveBattery)
        assertEquals(60f, parsed.peakRefreshRateHz)
        assertNull(parsed.minRefreshRateHz)
        assertEquals(0.5f, parsed.animationScale)
        assertEquals(FreezerMode.ENABLED, parsed.freezerMode)
        assertTrue(parsed.stayAwakeWhileCharging)
        assertEquals(30, parsed.screenTimeoutSeconds)
        assertTrue(parsed.fixedPerformanceMode)
        assertEquals("schedutil", parsed.cpuGovernor)
        assertEquals(75, parsed.cpuMaxFreqPercent)
    }

    @Test
    fun `parseTelemetry parses battery, thermal, memory, cpu clocks, and governor`() {
        val raw = """
            ===BATTERY===
            Current Battery Service state:
              AC powered: true
              USB powered: false
              Wireless powered: false
              level: 84
              voltage: 4210
              temperature: 345
            ===THERMAL===
            Thermal Status: 1
            ===MEMINFO===
            MemTotal:        8000000 kB
            MemFree:          500000 kB
            MemAvailable:    3200000 kB
            ===CPUFREQ===
            1804800
            2400000
            2841600
            ===GOV===
            schedutil
        """.trimIndent()

        val telemetry = TweakCommandBuilder.parseTelemetry(raw, "Pixel 8", "Android 15")
        assertEquals(84, telemetry.batteryLevel)
        assertEquals(34.5f, telemetry.batteryTempC, 0.01f)
        assertEquals(4210, telemetry.batteryVoltageMv)
        assertTrue(telemetry.isCharging)
        assertEquals("AC Fast", telemetry.chargeSource)
        assertEquals(1, telemetry.thermalSeverity)
        assertEquals("Warm (Light)", telemetry.thermalStatusLabel)
        assertEquals(7812, telemetry.memTotalMb)
        assertEquals(3125, telemetry.memAvailableMb)
        assertEquals(listOf(1804, 2400, 2841), telemetry.cpuFreqsMhz)
        assertEquals("schedutil", telemetry.activeGovernor)
    }

    @Test
    fun `ShizuEngine detects unsupported Power HAL and game mode rejections`() = runTest {
        val fakeExecutor = ShellExecutor { cmd ->
            when {
                cmd.contains("set-fixed-performance-mode-enabled") -> ShellResult(
                    command = cmd,
                    exitCode = 1,
                    stdout = "",
                    stderr = "Failed to set FIXED_PERFORMANCE mode\nThis is likely because Power HAL AIDL is not implemented on this device",
                )
                cmd.contains("cmd game mode") -> ShellResult(
                    command = cmd,
                    exitCode = 0,
                    stdout = "Game mode: performance not supported by com.pubg.imobile",
                    stderr = "",
                )
                else -> ShellResult(command = cmd, exitCode = 0, stdout = "", stderr = "", uid = 2000, durationMs = 4)
            }
        }
        val engine = ShizuEngine(fakeExecutor, sdkInt = 35, deviceModel = "POCO F1", androidVersion = "15")

        val fixedReport = engine.applyFixedPerformanceMode(true)
        assertFalse(fixedReport.allSucceeded)
        assertEquals("Power HAL AIDL is not implemented on this device", fixedReport.unsupportedDetected)

        val gameReport = engine.setAppGameMode("com.pubg.imobile", GameModeSetting.PERFORMANCE)
        assertFalse(gameReport.allSucceeded)

        val standbyReport = engine.setAppStandbyBucket("com.example.social", StandbyBucket.RESTRICTED)
        assertTrue(standbyReport.allSucceeded)
    }

    @Test
    fun `parseCurrentSettings ignores Infinity refresh rate and clamps timeout safely`() {
        val raw = """
            peak_hz=Infinity
            min_hz=NaN
            anim_dur=Infinity
            timeout=2147483647
        """.trimIndent()
        val parsed = TweakCommandBuilder.parseCurrentSettings(raw)
        assertNull(parsed.peakRefreshRateHz)
        assertNull(parsed.minRefreshRateHz)
        assertEquals(1.0f, parsed.animationScale, 0.001f)
        assertEquals(3600, parsed.screenTimeoutSeconds)
    }

    @Test
    fun `parseCapabilities parses alternativeRefreshRates and enforces min less than or equal peak`() {
        val raw = """
            ===FPS===
            fps=120.0
            alternativeRefreshRates=[24.0, 48.0, 60.0, 90.0, 120.0]
        """.trimIndent()
        val caps = TweakCommandBuilder.parseCapabilities(raw)
        assertEquals(listOf(48, 60, 90, 120), caps.supportedRefreshRatesHz)

        val cmds = TweakCommandBuilder.commandsForProfile(
            profile = PresetProfiles.TURBO_GAMING.copy(peakRefreshRateHz = 60f, minRefreshRateHz = 120f),
            sdkInt = 35,
            capabilities = caps,
        )
        assertTrue(cmds.contains("settings put system peak_refresh_rate 60"))
        assertTrue(cmds.contains("settings put system min_refresh_rate 60"))
    }

    @Test
    fun `parseAppStandbyBuckets and parseAppGameModes handle am and dumpsys formats`() {
        val bucketsRaw = """
            com.example.a: 10
            com.example.b=active
            com.example.c: never
            com.example.d=exempted
        """.trimIndent()
        val parsedBuckets = TweakCommandBuilder.parseAppStandbyBuckets(bucketsRaw)
        assertEquals(StandbyBucket.ACTIVE, parsedBuckets["com.example.a"])
        assertEquals(StandbyBucket.ACTIVE, parsedBuckets["com.example.b"])
        assertEquals(StandbyBucket.RESTRICTED, parsedBuckets["com.example.c"])
        assertEquals(StandbyBucket.ACTIVE, parsedBuckets["com.example.d"])

        val gameDump = """
            GameModeManagerService:
              package: com.pubg.imobile
                gameMode=performance
              com.miHoYo.GenshinImpact
                mode=3
        """.trimIndent()
        val parsedGames = TweakCommandBuilder.parseAppGameModes(
            gameDump,
            setOf("com.pubg.imobile", "com.miHoYo.GenshinImpact"),
        )
        assertEquals(GameModeSetting.PERFORMANCE, parsedGames["com.pubg.imobile"])
        assertEquals(GameModeSetting.BATTERY, parsedGames["com.miHoYo.GenshinImpact"])
    }

    @Test
    fun `parseTelemetry handles missing thermal, dock charging, and missing temp cleanly`() {
        val raw = """
            ===BATTERY===
            Dock powered: true
            level: 90
            ===THERMAL===
            ===MEMINFO===
        """.trimIndent()
        val telemetry = TweakCommandBuilder.parseTelemetry(raw)
        assertEquals(ChargeSource.DOCK, telemetry.chargeSourceType)
        assertEquals(ThermalStatus.UNKNOWN, telemetry.thermalStatus)
        assertEquals(-1, telemetry.thermalSeverity)
        assertEquals(-1f, telemetry.batteryTempC, 0.01f)
    }

    @Test
    fun `ShizuEngine treats SecurityException on zero exit as logical failure`() = runTest {
        val executor = ShellExecutor { cmd ->
            ShellResult(
                command = cmd,
                exitCode = 0,
                stdout = "SecurityException: Permission denial while writing setting",
                stderr = "",
            )
        }
        val engine = ShizuEngine(executor, sdkInt = 35)
        val report = engine.applyAdaptiveBattery(true)
        assertFalse(report.allSucceeded)
    }
}
