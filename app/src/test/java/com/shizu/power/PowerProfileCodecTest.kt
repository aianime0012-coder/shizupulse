package com.shizu.power

import com.shizu.power.data.PowerProfileCodec
import com.shizu.power.model.FreezerMode
import com.shizu.power.model.PowerProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerProfileCodecTest {

    @Test
    fun `encodeProfiles and decodeProfiles preserve nullable refresh rates and flags`() {
        val original = listOf(
            PowerProfile(
                id = "custom_1",
                name = "Night Chill",
                subtitle = "Low heat reading mode",
                accentHex = 0xFF38BDF8,
                isBuiltIn = false,
                batterySaverEnabled = true,
                fixedPerformanceMode = false,
                adaptiveBattery = true,
                peakRefreshRateHz = 60f,
                minRefreshRateHz = null,
                animationScale = 0.5f,
                freezerMode = FreezerMode.ENABLED,
                stayAwakeWhileCharging = false,
                screenTimeoutSeconds = 45,
                trimBackgroundOnApply = false,
            ),
            PowerProfile(
                id = "custom_2",
                name = "Max Burst",
                subtitle = "Zero throttle",
                accentHex = 0xFFFB7185,
                isBuiltIn = false,
                batterySaverEnabled = false,
                fixedPerformanceMode = true,
                adaptiveBattery = false,
                peakRefreshRateHz = 144f,
                minRefreshRateHz = 120f,
                animationScale = 0f,
                freezerMode = FreezerMode.DISABLED,
                stayAwakeWhileCharging = true,
                screenTimeoutSeconds = 300,
                trimBackgroundOnApply = true,
            ),
        )

        val json = PowerProfileCodec.encodeProfiles(original)
        val decoded = PowerProfileCodec.decodeProfiles(json)

        assertEquals(2, decoded.size)
        assertEquals(original[0], decoded[0])
        assertNull(decoded[0].minRefreshRateHz)
        assertEquals(original[1], decoded[1])
    }

    @Test
    fun `decodeProfiles handles partial corruption, null string literals, and non-finite floats`() {
        val raw = """
            [
              null,
              {"id": null, "name": null},
              {"id": "preset_eco", "name": "Valid Name", "peakRefreshRateHz": "Infinity", "minRefreshRateHz": 120.0, "animationScale": "NaN", "cpuGovernor": "bad;cmd", "cpuMaxFreqPercent": 10},
              {"id": "custom_ok", "name": "Clean", "peakRefreshRateHz": 90.0, "minRefreshRateHz": 120.0, "cpuGovernor": "schedutil", "cpuMaxFreqPercent": 75}
            ]
        """.trimIndent()

        val decoded = PowerProfileCodec.decodeProfiles(raw)
        assertEquals(2, decoded.size)

        val first = decoded[0]
        assertNull(first.peakRefreshRateHz)
        assertEquals(120f, first.minRefreshRateHz)
        assertEquals(1.0f, first.animationScale, 0.001f)
        assertNull(first.cpuGovernor)
        assertEquals(50, first.cpuMaxFreqPercent)

        val sanitized = PowerProfileCodec.sanitizeCustomProfile(first)
        assertTrue(sanitized.id.startsWith("custom_"))
        assertFalse(sanitized.isBuiltIn)

        val second = decoded[1]
        assertEquals(90f, second.peakRefreshRateHz)
        assertEquals(90f, second.minRefreshRateHz)
        assertEquals("schedutil", second.cpuGovernor)
        assertEquals(75, second.cpuMaxFreqPercent)

        // Encoding profile with Infinity should safely drop non-finite floats instead of throwing JSONException
        val infinityProfile = PowerProfile(
            id = "inf",
            name = "Inf",
            subtitle = "Inf",
            accentHex = 0xFF00E5A3,
            peakRefreshRateHz = Float.POSITIVE_INFINITY,
            animationScale = Float.NaN,
        )
        val encoded = PowerProfileCodec.encodeProfile(infinityProfile).toString()
        assertTrue(encoded.contains("\"peakRefreshRateHz\":null"))
    }

    @Test
    fun `decodeProfiles returns empty list on malformed input`() {
        assertTrue(PowerProfileCodec.decodeProfiles("not json").isEmpty())
        assertTrue(PowerProfileCodec.decodeProfiles(null).isEmpty())
    }

    private fun assertFalse(condition: Boolean) = org.junit.Assert.assertFalse(condition)
}
