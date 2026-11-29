package com.security.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.security.app.data.security.PinManager
import com.security.app.data.security.PinVerifyResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SecurityAppRobolectricTest {

    @Test
    fun `app name matches Security`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Security", context.getString(R.string.app_name))
    }

    @Test
    fun `pin verification and 5-failure lockout work as specified`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testPrefs = context.getSharedPreferences("test_pin_vault", Context.MODE_PRIVATE)
        val pinManager = PinManager(testPrefs)
        pinManager.clearAll()
        pinManager.setPin("1234")

        val t0 = 1_000_000L
        assertTrue(pinManager.verifyPin("1234", t0) is PinVerifyResult.Success)

        // 4 failed attempts return Invalid with remaining count
        for (attempt in 1..4) {
            val res = pinManager.verifyPin("0000", t0 + attempt * 1000L)
            assertTrue(res is PinVerifyResult.Invalid)
            assertEquals(5 - attempt, (res as PinVerifyResult.Invalid).attemptsRemaining)
        }

        // 5th failure triggers 10-minute (600s) lockout
        val lockout = pinManager.verifyPin("0000", t0 + 5000L)
        assertTrue(lockout is PinVerifyResult.LockedOut)
        assertEquals(600L, (lockout as PinVerifyResult.LockedOut).remainingSeconds)

        // Even correct PIN is rejected during lockout
        val duringLockout = pinManager.verifyPin("1234", t0 + 10_000L)
        assertTrue(duringLockout is PinVerifyResult.LockedOut)

        // Succeeds after 10 minutes + 1s
        val afterLockout = pinManager.verifyPin("1234", t0 + 5000L + PinManager.LOCKOUT_DURATION_MS + 1000L)
        assertTrue(afterLockout is PinVerifyResult.Success)
    }
}
