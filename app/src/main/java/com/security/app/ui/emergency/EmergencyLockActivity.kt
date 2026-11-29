package com.security.app.ui.emergency

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.security.app.ui.theme.SecurityTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * Full-screen over-lock-screen emergency activity.
 * Wakes the screen, shows above the lock screen, keeps the screen awake, and requires the
 * owner's PIN to silence the siren and disarm emergency mode.
 */
@AndroidEntryPoint
class EmergencyLockActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureLockScreenFlags()
        enableEdgeToEdge()

        setContent {
            SecurityTheme(darkTheme = true) {
                EmergencyLockScreen(
                    onDisarmed = {
                        finishAndRemoveTask()
                    }
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun configureLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(KEYGUARD_SERVICE) as? KeyguardManager
            km?.requestDismissKeyguard(this, null)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
