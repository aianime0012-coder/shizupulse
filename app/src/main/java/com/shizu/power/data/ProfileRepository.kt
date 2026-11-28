package com.shizu.power.data

import android.content.Context
import android.content.SharedPreferences
import com.shizu.power.model.CurrentDeviceTweaks
import com.shizu.power.model.FreezerMode
import com.shizu.power.model.PowerProfile
import com.shizu.power.model.PresetProfiles
import com.shizu.power.ui.theme.ShizuThemePrefs
import org.json.JSONArray
import org.json.JSONObject

object PowerProfileCodec {
    fun encodeProfiles(profiles: List<PowerProfile>): String {
        val arr = JSONArray()
        profiles.forEach { arr.put(encodeProfile(it)) }
        return arr.toString()
    }

    fun decodeProfiles(json: String?): List<PowerProfile> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList {
                for (i in 0 until arr.length()) {
                    decodeProfile(arr.getJSONObject(i))?.let { add(it) }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun encodeProfile(profile: PowerProfile): JSONObject = JSONObject().apply {
        put("id", profile.id)
        put("name", profile.name)
        put("subtitle", profile.subtitle)
        put("accentHex", profile.accentHex)
        put("isBuiltIn", profile.isBuiltIn)
        put("batterySaverEnabled", profile.batterySaverEnabled)
        put("fixedPerformanceMode", profile.fixedPerformanceMode)
        put("adaptiveBattery", profile.adaptiveBattery)
        if (profile.peakRefreshRateHz != null) {
            put("peakRefreshRateHz", profile.peakRefreshRateHz.toDouble())
        } else {
            put("peakRefreshRateHz", JSONObject.NULL)
        }
        if (profile.minRefreshRateHz != null) {
            put("minRefreshRateHz", profile.minRefreshRateHz.toDouble())
        } else {
            put("minRefreshRateHz", JSONObject.NULL)
        }
        put("animationScale", profile.animationScale.toDouble())
        put("freezerMode", profile.freezerMode.name)
        put("stayAwakeWhileCharging", profile.stayAwakeWhileCharging)
        put("screenTimeoutSeconds", profile.screenTimeoutSeconds)
        put("trimBackgroundOnApply", profile.trimBackgroundOnApply)
        if (profile.cpuGovernor != null) {
            put("cpuGovernor", profile.cpuGovernor)
        } else {
            put("cpuGovernor", JSONObject.NULL)
        }
        put("cpuMaxFreqPercent", profile.cpuMaxFreqPercent)
    }

    fun decodeProfile(obj: JSONObject): PowerProfile? {
        val id = obj.optString("id")
        val name = obj.optString("name")
        if (id.isBlank() || name.isBlank()) return null

        val peakHz = if (obj.isNull("peakRefreshRateHz")) {
            null
        } else {
            obj.optDouble("peakRefreshRateHz", -1.0).takeIf { it > 0.0 }?.toFloat()
        }
        val minHz = if (obj.isNull("minRefreshRateHz")) {
            null
        } else {
            obj.optDouble("minRefreshRateHz", -1.0).takeIf { it > 0.0 }?.toFloat()
        }
        val freezerName = obj.optString("freezerMode", FreezerMode.DEFAULT.name)
        val freezer = runCatching { FreezerMode.valueOf(freezerName) }.getOrDefault(FreezerMode.DEFAULT)
        val governor = if (obj.isNull("cpuGovernor")) null else obj.optString("cpuGovernor").ifBlank { null }

        return PowerProfile(
            id = id,
            name = name,
            subtitle = obj.optString("subtitle", "Custom Shizu profile"),
            accentHex = obj.optLong("accentHex", 0xFFA78BFA),
            isBuiltIn = obj.optBoolean("isBuiltIn", false),
            batterySaverEnabled = obj.optBoolean("batterySaverEnabled", false),
            fixedPerformanceMode = obj.optBoolean("fixedPerformanceMode", false),
            adaptiveBattery = obj.optBoolean("adaptiveBattery", true),
            peakRefreshRateHz = peakHz,
            minRefreshRateHz = minHz,
            animationScale = obj.optDouble("animationScale", 1.0).toFloat(),
            freezerMode = freezer,
            stayAwakeWhileCharging = obj.optBoolean("stayAwakeWhileCharging", false),
            screenTimeoutSeconds = obj.optInt("screenTimeoutSeconds", 60),
            trimBackgroundOnApply = obj.optBoolean("trimBackgroundOnApply", false),
            cpuGovernor = governor,
            cpuMaxFreqPercent = obj.optInt("cpuMaxFreqPercent", 100).coerceIn(50, 100),
        )
    }
}

class ProfileRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAllProfiles(): List<PowerProfile> {
        val custom = PowerProfileCodec.decodeProfiles(prefs.getString(KEY_CUSTOM_PROFILES, null))
        return PresetProfiles.all + custom
    }

    fun saveCustomProfile(profile: PowerProfile) {
        val clean = profile.copy(isBuiltIn = false)
        val existing = PowerProfileCodec.decodeProfiles(prefs.getString(KEY_CUSTOM_PROFILES, null))
            .filterNot { it.id == clean.id }
        val updated = existing + clean
        prefs.edit().putString(KEY_CUSTOM_PROFILES, PowerProfileCodec.encodeProfiles(updated)).apply()
    }

    fun deleteCustomProfile(id: String) {
        val existing = PowerProfileCodec.decodeProfiles(prefs.getString(KEY_CUSTOM_PROFILES, null))
            .filterNot { it.id == id }
        prefs.edit().putString(KEY_CUSTOM_PROFILES, PowerProfileCodec.encodeProfiles(existing)).apply()
        if (getActiveProfileId() == id) {
            setActiveProfileId(null)
        }
    }

    fun getActiveProfileId(): String? = prefs.getString(KEY_ACTIVE_PROFILE_ID, null)

    fun setActiveProfileId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, id).apply()
    }

    fun hasOriginalSnapshot(): Boolean = !prefs.getString(KEY_ORIGINAL_SNAPSHOT, null).isNullOrBlank()

    fun getDarkTheme(): Boolean = prefs.getBoolean(ShizuThemePrefs.KEY_DARK_THEME, true)

    fun setDarkTheme(enabled: Boolean) {
        prefs.edit().putBoolean(ShizuThemePrefs.KEY_DARK_THEME, enabled).apply()
    }

    fun getAutoBatterySaver(): Boolean = prefs.getBoolean(KEY_AUTO_BATTERY_SAVER, false)

    fun setAutoBatterySaver(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_BATTERY_SAVER, enabled).apply()
    }

    fun getAutoBatteryThreshold(): Int = prefs.getInt(KEY_AUTO_BATTERY_THRESHOLD, 20).coerceIn(5, 50)

    fun setAutoBatteryThreshold(percent: Int) {
        prefs.edit().putInt(KEY_AUTO_BATTERY_THRESHOLD, percent.coerceIn(5, 50)).apply()
    }

    fun saveOriginalSnapshotIfAbsent(tweaks: CurrentDeviceTweaks) {
        if (hasOriginalSnapshot()) return
        val snapshot = tweaks.toProfile(
            id = SNAPSHOT_ID,
            name = "Original Device State",
            subtitle = "Captured before first Shizu tweak",
            accentHex = 0xFF94A3B8,
        )
        prefs.edit()
            .putString(KEY_ORIGINAL_SNAPSHOT, PowerProfileCodec.encodeProfile(snapshot).toString())
            .apply()
    }

    fun loadOriginalSnapshot(): PowerProfile? {
        val raw = prefs.getString(KEY_ORIGINAL_SNAPSHOT, null) ?: return null
        return runCatching { PowerProfileCodec.decodeProfile(JSONObject(raw)) }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "shizu_profiles_prefs"
        private const val KEY_CUSTOM_PROFILES = "custom_profiles_json"
        private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
        private const val KEY_ORIGINAL_SNAPSHOT = "original_snapshot_json"
        private const val KEY_AUTO_BATTERY_SAVER = "auto_battery_saver"
        private const val KEY_AUTO_BATTERY_THRESHOLD = "auto_battery_threshold"
        private const val SNAPSHOT_ID = "original_snapshot"
    }
}
