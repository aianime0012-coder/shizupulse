package com.shizu.power.engine

import com.shizu.power.model.ChargeSource
import com.shizu.power.model.CpuPolicy
import com.shizu.power.model.CurrentDeviceTweaks
import com.shizu.power.model.DeviceCapabilities
import com.shizu.power.model.DeviceTelemetry
import com.shizu.power.model.FreezerMode
import com.shizu.power.model.GameModeSetting
import com.shizu.power.model.PowerProfile
import com.shizu.power.model.StandbyBucket
import com.shizu.power.model.ThermalStatus
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure command builder and Android shell output parser.
 * All external inputs (package names, governors, numeric bounds) are strictly validated
 * before composing shell commands.
 */
object TweakCommandBuilder {

    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
    private val GOVERNOR_REGEX = Regex("^[a-z0-9_]+$")
    private val POLICY_NAME_REGEX = Regex("^policy[0-9]+$")

    fun isValidPackageName(packageName: String): Boolean =
        PACKAGE_NAME_REGEX.matches(packageName)

    fun isValidGovernor(governor: String): Boolean =
        GOVERNOR_REGEX.matches(governor)

    fun commandsForProfile(
        profile: PowerProfile,
        sdkInt: Int,
        capabilities: DeviceCapabilities = DeviceCapabilities(),
        isRootShell: Boolean = false,
    ): List<String> {
        val cmds = mutableListOf<String>()
        cmds += setBatterySaverCommands(profile.batterySaverEnabled)
        if (sdkInt >= 30 && capabilities.fixedPerformanceSupported &&
            (profile.fixedPerformanceMode || profile.id != "original_snapshot")
        ) {
            cmds += setFixedPerformanceModeCommand(profile.fixedPerformanceMode)
        }
        cmds += setAdaptiveBatteryCommand(profile.adaptiveBattery)

        val maxSupportedHz = capabilities.maxSupportedRefreshRateHz?.toFloat()
        val effectivePeakHz = clampRefreshRate(profile.peakRefreshRateHz, maxSupportedHz)
        val rawMinHz = clampRefreshRate(profile.minRefreshRateHz, maxSupportedHz)
        val effectiveMinHz = if (rawMinHz != null && effectivePeakHz != null) {
            minOf(rawMinHz, effectivePeakHz)
        } else {
            rawMinHz
        }
        cmds += setPeakRefreshRateCommand(effectivePeakHz)
        cmds += setMinRefreshRateCommand(effectiveMinHz)

        cmds += setAnimationScaleCommands(profile.animationScale)
        if (sdkInt >= 31) {
            cmds += setFreezerModeCommand(profile.freezerMode)
        }
        cmds += setStayAwakeCommand(profile.stayAwakeWhileCharging)
        cmds += setScreenTimeoutCommand(profile.screenTimeoutSeconds)

        if (isRootShell && capabilities.cpuPolicies.isNotEmpty()) {
            profile.cpuGovernor?.let { gov ->
                if (isValidGovernor(gov)) {
                    cmds += setCpuGovernorCommands(capabilities.cpuPolicies, gov)
                }
            }
            cmds += setCpuMaxFreqPercentCommands(capabilities.cpuPolicies, profile.cpuMaxFreqPercent)
        }

        if (profile.trimBackgroundOnApply) {
            cmds += trimBackgroundAppsCommand()
        }
        return cmds
    }

    private fun clampRefreshRate(requestedHz: Float?, maxSupportedHz: Float?): Float? {
        val finite = requestedHz?.takeIf { it.isFinite() && it > 0f } ?: return null
        val bounded = finite.coerceIn(30f, 240f)
        return if (maxSupportedHz != null && maxSupportedHz.isFinite() && bounded > maxSupportedHz) {
            maxSupportedHz
        } else {
            bounded
        }
    }

    fun setBatterySaverCommands(enabled: Boolean): List<String> {
        val mode = if (enabled) "1" else "0"
        return listOf(
            "cmd power set-mode $mode",
            "settings put global low_power $mode",
        )
    }

    fun setFixedPerformanceModeCommand(enabled: Boolean): String =
        "cmd power set-fixed-performance-mode-enabled $enabled"

    fun setAdaptiveBatteryCommand(enabled: Boolean): String =
        "settings put global adaptive_battery_management_enabled ${if (enabled) 1 else 0}"

    fun setPeakRefreshRateCommand(hz: Float?): String {
        val clean = hz?.takeIf { it.isFinite() && it > 0f }
        return if (clean == null) {
            "settings delete system peak_refresh_rate"
        } else {
            val clamped = clean.coerceIn(30f, 240f)
            "settings put system peak_refresh_rate ${formatFloat(clamped)}"
        }
    }

    fun setMinRefreshRateCommand(hz: Float?): String {
        val clean = hz?.takeIf { it.isFinite() && it > 0f }
        return if (clean == null) {
            "settings delete system min_refresh_rate"
        } else {
            val clamped = clean.coerceIn(30f, 240f)
            "settings put system min_refresh_rate ${formatFloat(clamped)}"
        }
    }

    fun setAnimationScaleCommands(scale: Float): List<String> {
        val finite = if (scale.isFinite()) scale else 1.0f
        val clamped = finite.coerceIn(0f, 3f)
        val formatted = formatFloat(clamped)
        return listOf(
            "settings put global window_animation_scale $formatted",
            "settings put global transition_animation_scale $formatted",
            "settings put global animator_duration_scale $formatted",
        )
    }

    fun setFreezerModeCommand(mode: FreezerMode): String =
        "settings put global cached_apps_freezer ${mode.settingValue}"

    fun setStayAwakeCommand(enabled: Boolean): String =
        "settings put global stay_on_while_plugged_in ${if (enabled) 7 else 0}"

    fun setScreenTimeoutCommand(seconds: Int): String {
        val ms = seconds.coerceIn(10, 3600) * 1000L
        return "settings put system screen_off_timeout $ms"
    }

    fun trimBackgroundAppsCommand(): String = "am kill-all"

    fun setCpuGovernorCommands(policies: List<CpuPolicy>, governor: String): List<String> {
        require(isValidGovernor(governor)) { "Invalid governor: $governor" }
        return policies.mapNotNull { policy ->
            if (!POLICY_NAME_REGEX.matches(policy.name)) return@mapNotNull null
            if (!policy.availableGovernors.contains(governor)) return@mapNotNull null
            "echo $governor > /sys/devices/system/cpu/cpufreq/${policy.name}/scaling_governor"
        }
    }

    fun setCpuMaxFreqPercentCommands(policies: List<CpuPolicy>, percent: Int): List<String> {
        val clampedPct = percent.coerceIn(50, 100)
        return policies.mapNotNull { policy ->
            if (!POLICY_NAME_REGEX.matches(policy.name) || policy.maxFreqKhz <= 0) return@mapNotNull null
            val targetKhz = pickClosestFreqKhz(policy, clampedPct)
            "echo $targetKhz > /sys/devices/system/cpu/cpufreq/${policy.name}/scaling_max_freq"
        }
    }

    fun pickClosestFreqKhz(policy: CpuPolicy, percent: Int): Int {
        if (policy.maxFreqKhz <= 0) return policy.maxFreqKhz
        val clampedPct = percent.coerceIn(50, 100)
        if (clampedPct == 100) return policy.maxFreqKhz
        val safeMin = policy.minFreqKhz.coerceIn(0, policy.maxFreqKhz)
        val desired = (policy.maxFreqKhz * (clampedPct / 100f)).roundToInt()
            .coerceIn(safeMin, policy.maxFreqKhz)
        if (policy.availableFreqsKhz.isEmpty()) return desired
        return policy.availableFreqsKhz.minByOrNull { kotlin.math.abs(it - desired) } ?: desired
    }

    fun setAppGameModeCommand(packageName: String, mode: GameModeSetting): String {
        require(isValidPackageName(packageName)) { "Invalid package name: $packageName" }
        return "cmd game mode ${mode.cliValue} $packageName"
    }

    fun setAppStandbyBucketCommand(packageName: String, bucket: StandbyBucket): String {
        require(isValidPackageName(packageName)) { "Invalid package name: $packageName" }
        return "am set-standby-bucket $packageName ${bucket.cliValue}"
    }

    fun setAppBackgroundOpCommand(packageName: String, allow: Boolean): List<String> {
        require(isValidPackageName(packageName)) { "Invalid package name: $packageName" }
        val mode = if (allow) "allow" else "ignore"
        return listOf(
            "cmd appops set $packageName RUN_IN_BACKGROUND $mode",
            "cmd appops set $packageName RUN_ANY_IN_BACKGROUND $mode",
        )
    }

    fun readAllStandbyBucketsCommand(): String = "am get-standby-bucket 2>/dev/null"

    fun readAppStandbyBucketsBatchCommand(packageNames: List<String>): String {
        val safePkgs = packageNames.filter(::isValidPackageName)
        if (safePkgs.isEmpty()) return ""
        return safePkgs.joinToString("\n") { pkg ->
            "echo \"$pkg=$(am get-standby-bucket $pkg 2>/dev/null)\""
        }
    }

    fun parseAppStandbyBuckets(output: String): Map<String, StandbyBucket> {
        val result = mutableMapOf<String, StandbyBucket>()
        output.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val sepIdx = when {
                line.contains('=') -> line.indexOf('=')
                line.contains(':') -> line.indexOf(':')
                else -> -1
            }
            if (sepIdx > 0) {
                val pkg = line.substring(0, sepIdx).trim()
                val rawVal = line.substring(sepIdx + 1).trim()
                if (!isValidPackageName(pkg) || rawVal.isEmpty()) return@forEach
                val numeric = rawVal.toIntOrNull()
                val bucket = if (numeric != null) {
                    StandbyBucket.fromNumericCode(numeric)
                } else {
                    StandbyBucket.fromCli(rawVal)
                }
                if (bucket != null) {
                    result[pkg] = bucket
                }
            }
        }
        return result
    }

    fun readAppGameModesCommand(): String = "dumpsys game 2>/dev/null"

    fun parseAppGameModes(output: String, knownPackages: Set<String> = emptySet()): Map<String, GameModeSetting> {
        if (output.isBlank()) return emptyMap()
        val result = mutableMapOf<String, GameModeSetting>()
        var currentPkg: String? = null
        val pkgRegex = Regex("""([a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z0-9_]+)+)""")
        val modeRegex = Regex("""(?:mode|gameMode)\s*[=:]\s*([0-3]|standard|performance|battery)""", RegexOption.IGNORE_CASE)

        output.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty()) return@forEach
            val pkgCandidate = pkgRegex.findAll(line)
                .map { it.value }
                .firstOrNull { knownPackages.isEmpty() || knownPackages.contains(it) }
            if (pkgCandidate != null) {
                currentPkg = pkgCandidate
            }
            val pkg = currentPkg ?: return@forEach
            val modeMatch = modeRegex.find(line)?.groupValues?.getOrNull(1)
            if (modeMatch != null) {
                result[pkg] = GameModeSetting.fromRaw(modeMatch)
            }
        }
        return result
    }

    fun readCurrentSettingsBatchCommand(): String = """
        echo "low_power=$(settings get global low_power)"
        echo "adaptive_battery=$(settings get global adaptive_battery_management_enabled)"
        echo "peak_hz=$(settings get system peak_refresh_rate)"
        echo "min_hz=$(settings get system min_refresh_rate)"
        echo "win_anim=$(settings get global window_animation_scale)"
        echo "trans_anim=$(settings get global transition_animation_scale)"
        echo "anim_dur=$(settings get global animator_duration_scale)"
        echo "freezer=$(settings get global cached_apps_freezer)"
        echo "stay_awake=$(settings get global stay_on_while_plugged_in)"
        echo "timeout=$(settings get system screen_off_timeout)"
        echo "fixed_perf=$(dumpsys power 2>/dev/null | grep -m1 -E 'mFixedPerformanceModeEnabled|FixedPerformanceMode' || true)"
        echo "gov=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_governor 2>/dev/null || cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2>/dev/null || true)"
        echo "p0_cur=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_max_freq 2>/dev/null || true)"
        echo "p0_max=$(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_max_freq 2>/dev/null || cat /sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq 2>/dev/null || true)"
    """.trimIndent()

    fun readCapabilitiesBatchCommand(): String = """
        echo "===FPS==="
        dumpsys display 2>/dev/null | grep -oE '(fps=[0-9]+(\.[0-9]+)?|alternativeRefreshRates=\[[0-9., ]+\])' | sort -u
        echo "===CPUPOLICY==="
        for d in /sys/devices/system/cpu/cpufreq/policy[0-9]*; do
          [ -d "${'$'}d" ] || continue
          echo "POLICY=${'$'}(basename "${'$'}d")"
          echo "CPUS=${'$'}(cat "${'$'}d/affected_cpus" 2>/dev/null)"
          echo "GOV=${'$'}(cat "${'$'}d/scaling_governor" 2>/dev/null)"
          echo "GOVS=${'$'}(cat "${'$'}d/scaling_available_governors" 2>/dev/null)"
          echo "MIN=${'$'}(cat "${'$'}d/cpuinfo_min_freq" 2>/dev/null)"
          echo "MAX=${'$'}(cat "${'$'}d/cpuinfo_max_freq" 2>/dev/null)"
          echo "CURMAX=${'$'}(cat "${'$'}d/scaling_max_freq" 2>/dev/null)"
          echo "FREQS=${'$'}(cat "${'$'}d/scaling_available_frequencies" 2>/dev/null)"
        done
    """.trimIndent()

    fun readTelemetryBatchCommand(): String = """
        echo "===BATTERY==="
        dumpsys battery 2>/dev/null
        echo "===THERMAL==="
        dumpsys thermalservice 2>/dev/null | grep -iE 'Thermal Status|Current.*Status' | tail -n 5
        echo "===MEMINFO==="
        head -n 8 /proc/meminfo 2>/dev/null
        echo "===CPUFREQ==="
        for i in 0 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15; do
          f="/sys/devices/system/cpu/cpu${'$'}i/cpufreq/scaling_cur_freq"
          [ -r "${'$'}f" ] && cat "${'$'}f" 2>/dev/null
        done
        echo "===GOV==="
        cat /sys/devices/system/cpu/cpufreq/policy0/scaling_governor 2>/dev/null || cat /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor 2>/dev/null || true
    """.trimIndent()

    fun parseCapabilities(output: String, fixedPerformanceSupported: Boolean = true): DeviceCapabilities {
        val sections = splitSections(output)
        val fpsText = sections["FPS"].orEmpty()
        val policyText = sections["CPUPOLICY"].orEmpty()

        val directRates = Regex("fps=([0-9]+(?:\\.[0-9]+)?)")
            .findAll(fpsText)
            .mapNotNull { it.groupValues.getOrNull(1)?.toFloatOrNull()?.takeIf { f -> f.isFinite() }?.roundToInt() }
        val altRates = Regex("alternativeRefreshRates=\\[([^\\]]+)]")
            .findAll(fpsText)
            .flatMap { match ->
                match.groupValues[1].split(',').asSequence()
                    .mapNotNull { token ->
                        token.trim().toFloatOrNull()?.takeIf { f -> f.isFinite() }?.roundToInt()
                    }
            }

        val rates = (directRates + altRates)
            .filter { it in 30..240 }
            .distinct()
            .sorted()
            .toList()

        val policies = parseCpuPolicies(policyText)

        return DeviceCapabilities(
            supportedRefreshRatesHz = rates,
            fixedPerformanceSupported = fixedPerformanceSupported,
            cpuPolicies = policies,
        )
    }

    private fun parseCpuPolicies(text: String): List<CpuPolicy> {
        val policies = mutableListOf<CpuPolicy>()
        var name: String? = null
        var cpus = ""
        var gov = ""
        var govs = emptyList<String>()
        var minKhz = 0
        var maxKhz = 0
        var curMaxKhz = 0
        var freqs = emptyList<Int>()

        fun flush() {
            val n = name ?: return
            if (maxKhz > 0) {
                policies += CpuPolicy(
                    name = n,
                    affectedCpus = cpus,
                    currentGovernor = gov,
                    availableGovernors = govs,
                    minFreqKhz = minKhz,
                    maxFreqKhz = maxKhz,
                    currentMaxFreqKhz = if (curMaxKhz > 0) curMaxKhz else maxKhz,
                    availableFreqsKhz = freqs,
                )
            }
        }

        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("POLICY=") -> {
                    flush()
                    name = line.removePrefix("POLICY=").trim()
                    cpus = ""
                    gov = ""
                    govs = emptyList()
                    minKhz = 0
                    maxKhz = 0
                    curMaxKhz = 0
                    freqs = emptyList()
                }
                line.startsWith("CPUS=") -> cpus = line.removePrefix("CPUS=").trim()
                line.startsWith("GOV=") -> gov = line.removePrefix("GOV=").trim()
                line.startsWith("GOVS=") -> {
                    govs = line.removePrefix("GOVS=").trim()
                        .split(Regex("\\s+"))
                        .filter { it.isNotBlank() }
                }
                line.startsWith("MIN=") -> minKhz = line.removePrefix("MIN=").trim().toIntOrNull() ?: 0
                line.startsWith("MAX=") -> maxKhz = line.removePrefix("MAX=").trim().toIntOrNull() ?: 0
                line.startsWith("CURMAX=") -> curMaxKhz = line.removePrefix("CURMAX=").trim().toIntOrNull() ?: 0
                line.startsWith("FREQS=") -> {
                    freqs = line.removePrefix("FREQS=").trim()
                        .split(Regex("\\s+"))
                        .mapNotNull { it.toIntOrNull() }
                        .sorted()
                }
            }
        }
        flush()
        return policies
    }

    fun parseCurrentSettings(output: String): CurrentDeviceTweaks {
        val map = mutableMapOf<String, String>()
        output.lineSequence().forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) {
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                map[key] = value
            }
        }

        val lowPower = map["low_power"] == "1"
        val adaptive = map["adaptive_battery"] != "0"
        val peakHz = parseNullablePositiveFloat(map["peak_hz"])
        val minHz = parseNullablePositiveFloat(map["min_hz"])
        val animScale = parseNullableFloat(map["anim_dur"])
            ?: parseNullableFloat(map["win_anim"])
            ?: 1.0f
        val freezer = FreezerMode.fromSetting(map["freezer"])
        val stayAwake = (map["stay_awake"]?.toIntOrNull() ?: 0) > 0
        val timeoutMs = map["timeout"]?.toLongOrNull() ?: 60_000L
        val timeoutSec = (timeoutMs / 1000L).coerceIn(10L, 3600L).toInt()
        val fixedPerfLine = map["fixed_perf"].orEmpty().lowercase()
        val fixedPerf = fixedPerfLine.contains("true")
        val gov = map["gov"]?.takeIf { it.isNotBlank() && isValidGovernor(it) }
        val p0Cur = map["p0_cur"]?.toIntOrNull() ?: 0
        val p0Max = map["p0_max"]?.toIntOrNull() ?: 0
        val maxPct = if (p0Max > 0 && p0Cur > 0) {
            ((p0Cur.toFloat() / p0Max) * 100f).roundToInt().coerceIn(50, 100)
        } else {
            100
        }

        return CurrentDeviceTweaks(
            batterySaverEnabled = lowPower,
            fixedPerformanceMode = fixedPerf,
            adaptiveBattery = adaptive,
            peakRefreshRateHz = peakHz,
            minRefreshRateHz = minHz,
            animationScale = animScale,
            freezerMode = freezer,
            stayAwakeWhileCharging = stayAwake,
            screenTimeoutSeconds = timeoutSec,
            cpuGovernor = gov,
            cpuMaxFreqPercent = maxPct,
        )
    }

    fun parseTelemetry(
        output: String,
        deviceModel: String = "",
        androidVersion: String = "",
    ): DeviceTelemetry {
        val sections = splitSections(output)
        val batteryLines = sections["BATTERY"].orEmpty()
        val thermalLines = sections["THERMAL"].orEmpty()
        val memLines = sections["MEMINFO"].orEmpty()
        val cpuLines = sections["CPUFREQ"].orEmpty()
        val govLine = sections["GOV"].orEmpty().trim().takeIf { it.isNotBlank() }

        var level = -1
        var tempTenths: Int? = null
        var voltageMv = 0
        var ac = false
        var usb = false
        var wireless = false
        var dock = false

        batteryLines.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("level:") -> level = line.substringAfter(':').trim().toIntOrNull() ?: level
                line.startsWith("temperature:") -> tempTenths = line.substringAfter(':').trim().toIntOrNull()
                line.startsWith("voltage:") -> voltageMv = line.substringAfter(':').trim().toIntOrNull() ?: voltageMv
                line.startsWith("AC powered:") -> ac = line.substringAfter(':').trim().equals("true", ignoreCase = true)
                line.startsWith("USB powered:") -> usb = line.substringAfter(':').trim().equals("true", ignoreCase = true)
                line.startsWith("Wireless powered:") -> wireless = line.substringAfter(':').trim().equals("true", ignoreCase = true)
                line.startsWith("Dock powered:") -> dock = line.substringAfter(':').trim().equals("true", ignoreCase = true)
            }
        }

        val chargeSourceType = when {
            ac -> ChargeSource.AC_FAST
            usb -> ChargeSource.USB
            wireless -> ChargeSource.WIRELESS
            dock -> ChargeSource.DOCK
            batteryLines.isNotBlank() -> ChargeSource.BATTERY
            else -> ChargeSource.UNKNOWN
        }
        val chargeSource = when (chargeSourceType) {
            ChargeSource.AC_FAST -> "AC Fast"
            ChargeSource.USB -> "USB"
            ChargeSource.WIRELESS -> "Wireless"
            ChargeSource.DOCK -> "Dock"
            ChargeSource.BATTERY -> "Battery"
            ChargeSource.UNKNOWN -> "Unknown"
        }

        val (thermalStatus, thermalSeverity, thermalLabel) = parseThermalStatus(thermalLines)
        val (memTotalMb, memAvailMb) = parseMemInfo(memLines)
        val cpuFreqsMhz = cpuLines.lineSequence()
            .mapNotNull { it.trim().toIntOrNull() }
            .map { khz -> khz / 1000 }
            .filter { it > 0 }
            .toList()

        return DeviceTelemetry(
            batteryLevel = level,
            batteryTempC = tempTenths?.let { it / 10f } ?: -1f,
            batteryVoltageMv = voltageMv,
            isCharging = ac || usb || wireless || dock,
            chargeSource = chargeSource,
            chargeSourceType = chargeSourceType,
            thermalStatusLabel = thermalLabel,
            thermalStatus = thermalStatus,
            thermalSeverity = thermalSeverity,
            memTotalMb = memTotalMb,
            memAvailableMb = memAvailMb,
            cpuFreqsMhz = cpuFreqsMhz,
            activeGovernor = govLine,
            deviceModel = deviceModel,
            androidVersion = androidVersion,
        )
    }

    private fun parseThermalStatus(thermalText: String): Triple<ThermalStatus, Int, String> {
        val statusMatch = Regex("(?:Thermal|Current.*)\\s+Status:\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .findAll(thermalText)
            .lastOrNull()
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (statusMatch == null) {
            return Triple(ThermalStatus.UNKNOWN, -1, "Unknown")
        }
        val (status, label) = when (statusMatch) {
            0 -> ThermalStatus.COOL to "Cool (Nominal)"
            1 -> ThermalStatus.WARM to "Warm (Light)"
            2 -> ThermalStatus.MODERATE to "Moderate"
            3 -> ThermalStatus.HOT to "Hot (Throttling)"
            4 -> ThermalStatus.CRITICAL to "Critical"
            5 -> ThermalStatus.EMERGENCY to "Emergency"
            6 -> ThermalStatus.SHUTDOWN to "Shutdown"
            else -> ThermalStatus.UNKNOWN to "Status $statusMatch"
        }
        return Triple(status, statusMatch, label)
    }

    private fun parseMemInfo(memText: String): Pair<Int, Int> {
        var totalKb = 0L
        var availKb = 0L
        memText.lineSequence().forEach { line ->
            when {
                line.startsWith("MemTotal:") -> totalKb = extractKb(line)
                line.startsWith("MemAvailable:") -> availKb = extractKb(line)
            }
        }
        return (totalKb / 1024L).toInt() to (availKb / 1024L).toInt()
    }

    private fun extractKb(line: String): Long =
        Regex("(\\d+)").find(line)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

    private fun splitSections(output: String): Map<String, String> {
        val result = mutableMapOf<String, StringBuilder>()
        var currentKey: String? = null
        output.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("===") && trimmed.endsWith("===") && trimmed.length > 6) {
                currentKey = trimmed.removePrefix("===").removeSuffix("===")
                result.putIfAbsent(currentKey!!, StringBuilder())
            } else if (currentKey != null) {
                result[currentKey]?.appendLine(line)
            }
        }
        return result.mapValues { it.value.toString() }
    }

    private fun parseNullablePositiveFloat(raw: String?): Float? {
        val value = parseNullableFloat(raw) ?: return null
        return if (value > 0f) value else null
    }

    private fun parseNullableFloat(raw: String?): Float? {
        if (raw.isNullOrBlank() || raw.equals("null", ignoreCase = true)) return null
        return raw.toFloatOrNull()?.takeIf { it.isFinite() }
    }

    private fun formatFloat(value: Float): String {
        val safe = if (value.isFinite()) value else 1.0f
        return if (safe % 1f == 0f) {
            safe.toInt().toString()
        } else {
            String.format(Locale.US, "%.2f", safe).trimEnd('0').trimEnd('.')
        }
    }
}
