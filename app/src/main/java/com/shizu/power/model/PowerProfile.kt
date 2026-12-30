package com.shizu.power.model

enum class FreezerMode(val settingValue: String, val label: String) {
    DEFAULT("device_default", "System Default"),
    ENABLED("enabled", "Enabled (Save RAM & Battery)"),
    DISABLED("disabled", "Disabled (Max Responsiveness)");

    companion object {
        fun fromSetting(raw: String?): FreezerMode {
            val normalized = raw?.trim()?.lowercase()
            return entries.firstOrNull { it.settingValue == normalized } ?: DEFAULT
        }
    }
}

enum class StandbyBucket(val cliValue: String, val label: String) {
    ACTIVE("active", "Active"),
    WORKING_SET("working_set", "Working Set"),
    FREQUENT("frequent", "Frequent"),
    RARE("rare", "Rare"),
    RESTRICTED("restricted", "Restricted");

    companion object {
        fun fromCli(raw: String?): StandbyBucket? {
            return when (val normalized = raw?.trim()?.lowercase()) {
                "active", "exempted" -> ACTIVE
                "working_set", "working" -> WORKING_SET
                "frequent" -> FREQUENT
                "rare" -> RARE
                "restricted", "never" -> RESTRICTED
                else -> entries.firstOrNull { it.cliValue == normalized }
            }
        }

        fun fromNumericCode(code: Int?): StandbyBucket = when (code) {
            5, 10 -> ACTIVE
            20 -> WORKING_SET
            30 -> FREQUENT
            40 -> RARE
            45, 50 -> RESTRICTED
            else -> WORKING_SET
        }
    }
}

enum class GameModeSetting(val cliValue: String, val label: String) {
    STANDARD("standard", "Standard"),
    PERFORMANCE("performance", "Performance"),
    BATTERY("battery", "Battery");

    companion object {
        fun fromRaw(raw: String?): GameModeSetting {
            val normalized = raw?.trim()?.lowercase()
            return when {
                normalized == "2" || normalized == "performance" -> PERFORMANCE
                normalized == "3" || normalized == "battery" -> BATTERY
                else -> STANDARD
            }
        }
    }
}

enum class ChargeSource {
    AC_FAST,
    USB,
    WIRELESS,
    DOCK,
    BATTERY,
    UNKNOWN,
}

enum class ThermalStatus(val severity: Int) {
    UNKNOWN(-1),
    COOL(0),
    WARM(1),
    MODERATE(2),
    HOT(3),
    CRITICAL(4),
    EMERGENCY(5),
    SHUTDOWN(6),
}

data class CpuPolicy(
    val name: String,
    val affectedCpus: String,
    val currentGovernor: String,
    val availableGovernors: List<String>,
    val minFreqKhz: Int,
    val maxFreqKhz: Int,
    val currentMaxFreqKhz: Int,
    val availableFreqsKhz: List<Int>,
) {
    val maxFreqPercent: Int
        get() = if (maxFreqKhz > 0) {
            ((currentMaxFreqKhz.toFloat() / maxFreqKhz) * 100f).toInt().coerceIn(50, 100)
        } else {
            100
        }
}

data class DeviceCapabilities(
    val supportedRefreshRatesHz: List<Int> = emptyList(),
    val fixedPerformanceSupported: Boolean = true,
    val cpuPolicies: List<CpuPolicy> = emptyList(),
) {
    val maxSupportedRefreshRateHz: Int?
        get() = supportedRefreshRatesHz.maxOrNull()
}

data class PowerProfile(
    val id: String,
    val name: String,
    val subtitle: String,
    val accentHex: Long,
    val isBuiltIn: Boolean = false,
    val batterySaverEnabled: Boolean = false,
    val fixedPerformanceMode: Boolean = false,
    val adaptiveBattery: Boolean = true,
    /** Peak refresh rate in Hz; null restores system auto/default. */
    val peakRefreshRateHz: Float? = null,
    /** Minimum refresh rate in Hz; null restores system auto/default. */
    val minRefreshRateHz: Float? = null,
    val animationScale: Float = 1.0f,
    val freezerMode: FreezerMode = FreezerMode.DEFAULT,
    val stayAwakeWhileCharging: Boolean = false,
    val screenTimeoutSeconds: Int = 60,
    val trimBackgroundOnApply: Boolean = false,
    /** Optional CPU governor (applied when Shizuku has Root UID 0 cpufreq access). */
    val cpuGovernor: String? = null,
    /** CPU cluster max frequency cap percentage (50..100, applied when Root UID 0). */
    val cpuMaxFreqPercent: Int = 100,
)

object PresetProfiles {
    val ECO_WHISPER = PowerProfile(
        id = "preset_eco",
        name = "Eco Whisper",
        subtitle = "Battery saver ON · 60 Hz cap · 75% CPU cap · 0.5x animations",
        accentHex = 0xFF00E5A3,
        isBuiltIn = true,
        batterySaverEnabled = true,
        fixedPerformanceMode = false,
        adaptiveBattery = true,
        peakRefreshRateHz = 60f,
        minRefreshRateHz = null,
        animationScale = 0.5f,
        freezerMode = FreezerMode.ENABLED,
        stayAwakeWhileCharging = false,
        screenTimeoutSeconds = 30,
        trimBackgroundOnApply = false,
        cpuGovernor = "schedutil",
        cpuMaxFreqPercent = 75,
    )

    val BALANCED_DAILY = PowerProfile(
        id = "preset_balanced",
        name = "Balanced Daily",
        subtitle = "Stock responsiveness · Auto refresh · 100% schedutil",
        accentHex = 0xFF38BDF8,
        isBuiltIn = true,
        batterySaverEnabled = false,
        fixedPerformanceMode = false,
        adaptiveBattery = true,
        peakRefreshRateHz = null,
        minRefreshRateHz = null,
        animationScale = 1.0f,
        freezerMode = FreezerMode.DEFAULT,
        stayAwakeWhileCharging = false,
        screenTimeoutSeconds = 60,
        trimBackgroundOnApply = false,
        cpuGovernor = "schedutil",
        cpuMaxFreqPercent = 100,
    )

    val PERFORMANCE_PRO = PowerProfile(
        id = "preset_performance",
        name = "Performance Pro",
        subtitle = "Max panel Hz · 100% CPU · 0.5x snappy animations",
        accentHex = 0xFFF59E0B,
        isBuiltIn = true,
        batterySaverEnabled = false,
        fixedPerformanceMode = true,
        adaptiveBattery = true,
        peakRefreshRateHz = 120f,
        minRefreshRateHz = null,
        animationScale = 0.5f,
        freezerMode = FreezerMode.ENABLED,
        stayAwakeWhileCharging = false,
        screenTimeoutSeconds = 120,
        trimBackgroundOnApply = false,
        cpuGovernor = "schedutil",
        cpuMaxFreqPercent = 100,
    )

    val TURBO_GAMING = PowerProfile(
        id = "preset_gaming",
        name = "Turbo Gaming",
        subtitle = "Performance governor · Max Hz lock · 0x anim · Trim background",
        accentHex = 0xFFFB7185,
        isBuiltIn = true,
        batterySaverEnabled = false,
        fixedPerformanceMode = true,
        adaptiveBattery = false,
        peakRefreshRateHz = 120f,
        minRefreshRateHz = 120f,
        animationScale = 0f,
        freezerMode = FreezerMode.DISABLED,
        stayAwakeWhileCharging = true,
        screenTimeoutSeconds = 300,
        trimBackgroundOnApply = true,
        cpuGovernor = "performance",
        cpuMaxFreqPercent = 100,
    )

    val all: List<PowerProfile> = listOf(
        ECO_WHISPER,
        BALANCED_DAILY,
        PERFORMANCE_PRO,
        TURBO_GAMING,
    )
}

data class DeviceTelemetry(
    val batteryLevel: Int = -1,
    val batteryTempC: Float = -1f,
    val batteryVoltageMv: Int = 0,
    val isCharging: Boolean = false,
    val chargeSource: String = "Unknown",
    val chargeSourceType: ChargeSource = ChargeSource.UNKNOWN,
    val thermalStatusLabel: String = "Unknown",
    val thermalStatus: ThermalStatus = ThermalStatus.UNKNOWN,
    val thermalSeverity: Int = -1,
    val memTotalMb: Int = 0,
    val memAvailableMb: Int = 0,
    val cpuFreqsMhz: List<Int> = emptyList(),
    val activeGovernor: String? = null,
    val deviceModel: String = "",
    val androidVersion: String = "",
) {
    val memUsedMb: Int get() = (memTotalMb - memAvailableMb).coerceAtLeast(0)
    val memUsedFraction: Float
        get() = if (memTotalMb > 0) (memUsedMb.toFloat() / memTotalMb).coerceIn(0f, 1f) else 0f
}

data class CurrentDeviceTweaks(
    val batterySaverEnabled: Boolean = false,
    val fixedPerformanceMode: Boolean = false,
    val adaptiveBattery: Boolean = true,
    val peakRefreshRateHz: Float? = null,
    val minRefreshRateHz: Float? = null,
    val animationScale: Float = 1.0f,
    val freezerMode: FreezerMode = FreezerMode.DEFAULT,
    val stayAwakeWhileCharging: Boolean = false,
    val screenTimeoutSeconds: Int = 60,
    val cpuGovernor: String? = null,
    val cpuMaxFreqPercent: Int = 100,
) {
    fun toProfile(
        id: String,
        name: String,
        subtitle: String,
        accentHex: Long = 0xFFA78BFA,
    ): PowerProfile = PowerProfile(
        id = id,
        name = name,
        subtitle = subtitle,
        accentHex = accentHex,
        isBuiltIn = false,
        batterySaverEnabled = batterySaverEnabled,
        fixedPerformanceMode = fixedPerformanceMode,
        adaptiveBattery = adaptiveBattery,
        peakRefreshRateHz = peakRefreshRateHz,
        minRefreshRateHz = minRefreshRateHz,
        animationScale = animationScale,
        freezerMode = freezerMode,
        stayAwakeWhileCharging = stayAwakeWhileCharging,
        screenTimeoutSeconds = screenTimeoutSeconds,
        trimBackgroundOnApply = false,
        cpuGovernor = cpuGovernor,
        cpuMaxFreqPercent = cpuMaxFreqPercent,
    )
}

data class AppPowerItem(
    val packageName: String,
    val label: String,
    val isGame: Boolean,
    val gameMode: GameModeSetting = GameModeSetting.STANDARD,
    val standbyBucket: StandbyBucket = StandbyBucket.WORKING_SET,
)
