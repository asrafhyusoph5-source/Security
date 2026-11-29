package com.security.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.BuiltInCommandRole
import com.security.app.data.model.CommandProfile
import com.security.app.data.security.CommandConfigStore
import com.security.app.data.security.PinManager
import com.security.app.data.security.PinStorageState
import com.security.app.data.security.PinVerifyResult
import com.security.app.domain.RemoteActionType
import com.security.app.domain.RemoteCommandParser
import com.security.app.service.RemoteControlStatusTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun `pin verification, setupComplete persistence and 5-failure lockout work as specified`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testPrefs = context.getSharedPreferences("test_pin_vault", Context.MODE_PRIVATE)
        val pinManager = PinManager(testPrefs)
        pinManager.clearAll()
        assertEquals(PinStorageState.NOT_CONFIGURED, pinManager.getStorageState())
        assertFalse(pinManager.isSetupComplete())

        pinManager.setPin("1234")
        assertEquals(PinStorageState.READY, pinManager.getStorageState())
        assertTrue(pinManager.isSetupComplete())

        val t0 = 1_000_000L
        assertTrue(pinManager.verifyPin("1234", t0) is PinVerifyResult.Success)

        for (attempt in 1..4) {
            val res = pinManager.verifyPin("0000", t0 + attempt * 1000L)
            assertTrue(res is PinVerifyResult.Invalid)
            assertEquals(5 - attempt, (res as PinVerifyResult.Invalid).attemptsRemaining)
        }

        val lockout = pinManager.verifyPin("0000", t0 + 5000L)
        assertTrue(lockout is PinVerifyResult.LockedOut)
        assertEquals(600L, (lockout as PinVerifyResult.LockedOut).remainingSeconds)

        val duringLockout = pinManager.verifyPin("1234", t0 + 10_000L)
        assertTrue(duringLockout is PinVerifyResult.LockedOut)

        val afterLockout = pinManager.verifyPin("1234", t0 + 5000L + PinManager.LOCKOUT_DURATION_MS + 1000L)
        assertTrue(afterLockout is PinVerifyResult.Success)
    }

    @Test
    fun `remote control status tracker records listening state, commands and missing permissions`() {
        val tracker = RemoteControlStatusTracker()
        tracker.setServiceRunning(true)
        tracker.setListening(true, null)
        tracker.recordCommand("SIREN_ON", "done", "Siren turned ON")

        val current = tracker.status.value
        assertTrue(current.isServiceRunning)
        assertTrue(current.isListening)
        assertEquals("SIREN_ON", current.lastCommandAction)
        assertEquals("done", current.lastCommandStatus)
        assertNull(current.lastError)

        tracker.setMissingPermissions(listOf("Precise Location"))
        assertEquals("Missing permission(s): Precise Location", tracker.status.value.lastError)
    }

    @Test
    fun `remote command parser handles all siren and flashlight aliases, params and toggles`() {
        listOf("siren", "ALARM", "Siren_On", "SIREN_OFF", "alarm_on", "ALARM_OFF").forEach {
            assertEquals(RemoteActionType.SIREN, RemoteCommandParser.classifyAction(it))
        }
        listOf(
            "flashlight", "FLASH", "torch",
            "FLASH_ON", "flash_off", "FLASHLIGHT_ON", "Flashlight_Off"
        ).forEach {
            assertEquals(RemoteActionType.FLASHLIGHT, RemoteCommandParser.classifyAction(it))
        }
        assertEquals(RemoteActionType.UNKNOWN, RemoteCommandParser.classifyAction("REBOOT_DEVICE"))

        // Explicit _ON / _OFF suffix takes precedence over params
        assertTrue(RemoteCommandParser.resolveDesiredToggleState("SIREN_ON", mapOf("enabled" to false), currentState = true))
        assertFalse(RemoteCommandParser.resolveDesiredToggleState("FLASHLIGHT_OFF", mapOf("on" to true), currentState = true))

        // Params: enabled, on, state, value
        assertTrue(RemoteCommandParser.resolveDesiredToggleState("SIREN", mapOf("enabled" to true), currentState = false))
        assertFalse(RemoteCommandParser.resolveDesiredToggleState("ALARM", mapOf("on" to false), currentState = true))
        assertTrue(RemoteCommandParser.resolveDesiredToggleState("FLASHLIGHT", mapOf("state" to "on"), currentState = false))
        assertFalse(RemoteCommandParser.resolveDesiredToggleState("FLASH", mapOf("state" to "OFF"), currentState = true))
        assertTrue(RemoteCommandParser.resolveDesiredToggleState("TORCH", mapOf("value" to "true"), currentState = false))
        assertFalse(RemoteCommandParser.resolveDesiredToggleState("TORCH", mapOf("value" to "false"), currentState = true))

        // Toggle when no state param or suffix is supplied
        assertTrue(RemoteCommandParser.resolveDesiredToggleState("SIREN", emptyMap(), currentState = false))
        assertFalse(RemoteCommandParser.resolveDesiredToggleState("FLASHLIGHT", emptyMap(), currentState = true))
    }

    @Test
    fun `command config store validates keyword uniqueness and resets cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testPrefs = context.getSharedPreferences("test_cmd_vault", Context.MODE_PRIVATE)
        val store = CommandConfigStore(testPrefs)
        store.clearAll()

        // Duplicate keyword rejected
        assertNotNull(store.validateKeyword("stolen", "new_custom"))
        assertNull(store.validateKeyword("ALARM", "new_custom"))

        val added = store.upsertProfile(
            CommandProfile(
                id = "custom_alarm",
                role = BuiltInCommandRole.CUSTOM,
                keyword = "alarm",
                siren = true
            )
        )
        assertTrue(added.isSuccess)
        assertTrue(added.getOrThrow().profiles.any { it.keyword == "ALARM" })

        val updated = store.updateConfig {
            it.copy(gpsIntervalSeconds = 200, sirenVolumePercent = 5, strobeSpeedLevel = 9)
        }
        assertEquals(120, updated.gpsIntervalSeconds)
        assertEquals(10, updated.sirenVolumePercent)
        assertEquals(3, updated.strobeSpeedLevel)

        val reset = store.resetToDefaults()
        assertEquals(3, reset.profiles.size)
        assertEquals(10, reset.gpsIntervalSeconds)
        assertEquals(100, reset.sirenVolumePercent)
    }

    @Test
    fun `stable deviceId is deterministic across calls`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = PreferencesManager.computeStableDeviceId(context)
        val second = PreferencesManager.computeStableDeviceId(context)
        assertTrue(first.startsWith("dev_"))
        assertEquals(first, second)
    }
}
