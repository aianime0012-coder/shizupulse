package com.shizu.power

import com.shizu.power.shizuku.ShizukuConnectionState
import com.shizu.power.shizuku.ShizukuErrorKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuConnectionStateTest {

    @Test
    fun `isReady requires binder permission and either userService or remoteProcessFallback`() {
        assertFalse(ShizukuConnectionState().isReady)
        assertFalse(
            ShizukuConnectionState(
                isBinderAlive = true,
                hasPermission = true,
                isBinding = true,
            ).isReady
        )
        assertTrue(
            ShizukuConnectionState(
                isBinderAlive = true,
                hasPermission = true,
                isServiceBound = true,
                serviceUid = 2000,
            ).isReady
        )
        assertTrue(
            ShizukuConnectionState(
                isBinderAlive = true,
                hasPermission = true,
                usingRemoteProcessFallback = true,
                serviceUid = 2000,
            ).isReady
        )
    }

    @Test
    fun `timed out or revoked binding without fallback is not ready`() {
        val timedOut = ShizukuConnectionState(
            isBinderAlive = true,
            hasPermission = true,
            isBinding = false,
            bindTimedOut = true,
            errorKind = ShizukuErrorKind.BIND_TIMED_OUT,
            errorDetail = "API 13",
        )
        assertFalse(timedOut.isReady)

        val revoked = ShizukuConnectionState(
            isBinderAlive = true,
            hasPermission = false,
            errorKind = ShizukuErrorKind.PERMISSION_DENIED,
        )
        assertFalse(revoked.isReady)
    }
}
