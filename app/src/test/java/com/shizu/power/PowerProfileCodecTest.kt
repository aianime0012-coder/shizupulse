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
    fun `decodeProfiles returns empty list on malformed input`() {
        assertTrue(PowerProfileCodec.decodeProfiles("not json").isEmpty())
        assertTrue(PowerProfileCodec.decodeProfiles(null).isEmpty())
    }
}
