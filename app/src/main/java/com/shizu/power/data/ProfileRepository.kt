package com.shizu.power.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import com.shizu.power.engine.TweakCommandBuilder
import com.shizu.power.model.CurrentDeviceTweaks
import com.shizu.power.model.FreezerMode
import com.shizu.power.model.PowerProfile
import com.shizu.power.model.PresetProfiles
import com.shizu.power.ui.theme.ShizuThemePrefs
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

object PowerProfileCodec {
    private val RESERVED_IDS = PresetProfiles.all.map { it.id }.toSet() + "original_snapshot"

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
                    val obj = arr.optJSONObject(i) ?: continue
                    runCatching { decodeProfile(obj) }.getOrNull()?.let { add(it) }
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
        val peak = profile.peakRefreshRateHz?.takeIf { it.isFinite() && it > 0f }?.coerceIn(30f, 240f)
        val rawMin = profile.minRefreshRateHz?.takeIf { it.isFinite() && it > 0f }?.coerceIn(30f, 240f)
        val min = if (peak != null && rawMin != null) minOf(rawMin, peak) else rawMin
        put("peakRefreshRateHz", peak?.toDouble() ?: JSONObject.NULL)
        put("minRefreshRateHz", min?.toDouble() ?: JSONObject.NULL)
        val anim = if (profile.animationScale.isFinite()) profile.animationScale.coerceIn(0f, 3f) else 1.0f
        put("animationScale", anim.toDouble())
        put("freezerMode", profile.freezerMode.name)
        put("stayAwakeWhileCharging", profile.stayAwakeWhileCharging)
        put("screenTimeoutSeconds", profile.screenTimeoutSeconds.coerceIn(10, 3600))
        put("trimBackgroundOnApply", profile.trimBackgroundOnApply)
        val gov = profile.cpuGovernor?.takeIf { TweakCommandBuilder.isValidGovernor(it) }
        put("cpuGovernor", gov ?: JSONObject.NULL)
        put("cpuMaxFreqPercent", profile.cpuMaxFreqPercent.coerceIn(50, 100))
    }

    fun decodeProfile(obj: JSONObject): PowerProfile? {
        if (obj.isNull("id") || obj.isNull("name")) return null
        val id = obj.optString("id", "").trim()
        val name = obj.optString("name", "").trim()
        if (id.isBlank() || name.isBlank()) return null

        val subtitle = if (obj.isNull("subtitle")) {
            "Custom ShizuPulse profile"
        } else {
            obj.optString("subtitle", "Custom ShizuPulse profile").ifBlank { "Custom ShizuPulse profile" }
        }

        val peakHz = parseFinitePositiveFloat(obj, "peakRefreshRateHz")?.coerceIn(30f, 240f)
        val rawMinHz = parseFinitePositiveFloat(obj, "minRefreshRateHz")?.coerceIn(30f, 240f)
        val minHz = if (peakHz != null && rawMinHz != null) minOf(rawMinHz, peakHz) else rawMinHz

        val rawAnim = if (obj.isNull("animationScale")) 1.0 else obj.optDouble("animationScale", 1.0)
        val animScale = if (rawAnim.isFinite()) rawAnim.toFloat().coerceIn(0f, 3f) else 1.0f

        val freezerName = if (obj.isNull("freezerMode")) FreezerMode.DEFAULT.name else obj.optString("freezerMode", FreezerMode.DEFAULT.name)
        val freezer = runCatching { FreezerMode.valueOf(freezerName) }.getOrDefault(FreezerMode.DEFAULT)
        val governor = if (obj.isNull("cpuGovernor")) {
            null
        } else {
            obj.optString("cpuGovernor", "").trim().takeIf { TweakCommandBuilder.isValidGovernor(it) }
        }

        return PowerProfile(
            id = id,
            name = name,
            subtitle = subtitle,
            accentHex = obj.optLong("accentHex", 0xFFA78BFA),
            isBuiltIn = obj.optBoolean("isBuiltIn", false),
            batterySaverEnabled = obj.optBoolean("batterySaverEnabled", false),
            fixedPerformanceMode = obj.optBoolean("fixedPerformanceMode", false),
            adaptiveBattery = obj.optBoolean("adaptiveBattery", true),
            peakRefreshRateHz = peakHz,
            minRefreshRateHz = minHz,
            animationScale = animScale,
            freezerMode = freezer,
            stayAwakeWhileCharging = obj.optBoolean("stayAwakeWhileCharging", false),
            screenTimeoutSeconds = obj.optInt("screenTimeoutSeconds", 60).coerceIn(10, 3600),
            trimBackgroundOnApply = obj.optBoolean("trimBackgroundOnApply", false),
            cpuGovernor = governor,
            cpuMaxFreqPercent = obj.optInt("cpuMaxFreqPercent", 100).coerceIn(50, 100),
        )
    }

    fun sanitizeCustomProfile(profile: PowerProfile): PowerProfile {
        val safeId = if (profile.id in RESERVED_IDS || profile.id.isBlank()) {
            "custom_${UUID.randomUUID().toString().take(8)}"
        } else {
            profile.id
        }
        return profile.copy(id = safeId, isBuiltIn = false)
    }

    private fun parseFinitePositiveFloat(obj: JSONObject, key: String): Float? {
        if (obj.isNull(key)) return null
        val raw = obj.optDouble(key, Double.NaN)
        if (!raw.isFinite() || raw <= 0.0) return null
        return raw.toFloat()
    }
}

class ProfileRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    fun loadAllProfiles(): List<PowerProfile> = synchronized(lock) {
        val custom = PowerProfileCodec.decodeProfiles(prefs.getString(KEY_CUSTOM_PROFILES, null))
            .map { PowerProfileCodec.sanitizeCustomProfile(it) }
            .distinctBy { it.id }
        PresetProfiles.all + custom
    }

    fun saveCustomProfile(profile: PowerProfile) = saveCustomProfiles(listOf(profile))

    fun saveCustomProfiles(profiles: List<PowerProfile>) = synchronized(lock) {
        if (profiles.isEmpty()) return
        val existing = PowerProfileCodec.decodeProfiles(prefs.getString(KEY_CUSTOM_PROFILES, null))
            .map { PowerProfileCodec.sanitizeCustomProfile(it) }
            .toMutableList()
        profiles.forEach { incoming ->
            val clean = PowerProfileCodec.sanitizeCustomProfile(incoming)
            existing.removeAll { it.id == clean.id }
            existing.add(clean)
        }
        prefs.edit().putString(KEY_CUSTOM_PROFILES, PowerProfileCodec.encodeProfiles(existing)).apply()
    }

    fun deleteCustomProfile(id: String) = synchronized(lock) {
        val existing = PowerProfileCodec.decodeProfiles(prefs.getString(KEY_CUSTOM_PROFILES, null))
            .filterNot { it.id == id }
        prefs.edit().putString(KEY_CUSTOM_PROFILES, PowerProfileCodec.encodeProfiles(existing)).apply()
        if (getActiveProfileId() == id) {
            setActiveProfileId(null)
        }
    }

    fun clearAllCustomProfiles() = synchronized(lock) {
        val customIds = PowerProfileCodec.decodeProfiles(prefs.getString(KEY_CUSTOM_PROFILES, null))
            .map { it.id }
            .toSet()
        prefs.edit().putString(KEY_CUSTOM_PROFILES, "[]").apply()
        if (getActiveProfileId() in customIds) {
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

    fun getAppLanguage(): String = prefs.getString(KEY_APP_LANGUAGE, "").orEmpty()

    fun setAppLanguage(languageTag: String) {
        prefs.edit().putString(KEY_APP_LANGUAGE, languageTag).apply()
    }

    fun saveOriginalSnapshotIfAbsent(tweaks: CurrentDeviceTweaks, isRootShell: Boolean = false) = synchronized(lock) {
        val existing = loadOriginalSnapshot()
        if (existing != null) {
            if (isRootShell && existing.cpuGovernor == null && tweaks.cpuGovernor != null) {
                val upgraded = existing.copy(
                    cpuGovernor = tweaks.cpuGovernor,
                    cpuMaxFreqPercent = tweaks.cpuMaxFreqPercent,
                )
                prefs.edit()
                    .putString(KEY_ORIGINAL_SNAPSHOT, PowerProfileCodec.encodeProfile(upgraded).toString())
                    .apply()
            }
            return
        }
        val snapshot = tweaks.toProfile(
            id = SNAPSHOT_ID,
            name = "Original Device State",
            subtitle = "Captured before first ShizuPulse tweak",
            accentHex = 0xFF94A3B8,
        )
        prefs.edit()
            .putString(KEY_ORIGINAL_SNAPSHOT, PowerProfileCodec.encodeProfile(snapshot).toString())
            .apply()
    }

    fun loadOriginalSnapshot(): PowerProfile? = synchronized(lock) {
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
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val SNAPSHOT_ID = "original_snapshot"

        fun applyLocaleToContext(base: Context): Context {
            val prefs = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val tag = prefs.getString(KEY_APP_LANGUAGE, "").orEmpty().trim()
            if (tag.isEmpty()) {
                val sysLocale = Resources.getSystem().configuration.locales[0] ?: Locale.getDefault()
                Locale.setDefault(sysLocale)
                return base
            }
            val locale = Locale.forLanguageTag(tag)
            Locale.setDefault(locale)
            val config = Configuration(base.resources.configuration)
            config.setLocale(locale)
            return base.createConfigurationContext(config)
        }
    }
}
