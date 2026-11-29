package com.security.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.EventType
import com.security.app.data.repository.SecurityRepository
import com.security.app.domain.CommandDispatcher
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Restores anti-theft protection and active emergency mode after device reboot or app update.
 */
@AndroidEntryPoint
class BootCompletedReceiver : BroadcastReceiver() {

    @Inject lateinit var preferencesManager: PreferencesManager
    @Inject lateinit var commandDispatcher: CommandDispatcher
    @Inject lateinit var securityRepository: SecurityRepository

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }

        val pendingResult = runCatching { goAsync() }.getOrNull()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = preferencesManager.getSettings()
                if (!settings.deviceRegistered) return@launch

                if (settings.emergencyActive || preferencesManager.isEmergencyActiveSync()) {
                    Log.w(TAG, "Restoring EMERGENCY MODE after $action")
                    if (settings.deviceId.isNotBlank()) {
                        runCatching {
                            securityRepository.logEvent(
                                deviceId = settings.deviceId,
                                type = EventType.BOOT_RESTORED,
                                details = "Emergency mode restored automatically after $action",
                                success = true
                            )
                        }
                    }
                    commandDispatcher.startEmergencyServiceOrFallback("BOOT_RESTORE")
                } else {
                    commandDispatcher.ensureProtectionServiceRunning()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Boot recovery failed: ${e.message}", e)
            } finally {
                runCatching { pendingResult?.finish() }
            }
        }
    }

    companion object {
        private const val TAG = "BootCompletedReceiver"
    }
}
