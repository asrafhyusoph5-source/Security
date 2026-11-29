package com.security.app.domain

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceStatus
import com.security.app.data.model.EventType
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.PinManager
import com.security.app.data.security.PinVerifyResult
import com.security.app.hardware.ConnectivityHelper
import com.security.app.service.EmergencyService
import com.security.app.service.ProtectionService
import com.security.app.worker.EmergencyFallbackWorker
import com.security.app.worker.LocateWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CommandDispatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val pinManager: PinManager,
    private val securityRepository: SecurityRepository,
    private val connectivityHelper: ConnectivityHelper,
    private val workManager: WorkManager
) {
    suspend fun handleIncomingSms(sender: String, body: String) {
        val parsed = SmsCommandParser.parse(body) ?: return // Ignore malformed messages silently
        val settings = preferencesManager.getSettings()
        if (!settings.deviceRegistered || settings.deviceId.isBlank() || !pinManager.hasPin()) {
            Log.w(TAG, "SMS command received before device setup completed; ignoring.")
            return
        }

        val isTrusted = SmsCommandParser.isTrustedSender(sender, settings.trustedNumbers)

        // Authorize command:
        // If a PIN was provided, always validate it (and enforce 5-failure / 10-min lockout).
        // If no PIN was provided, allow only if sender is in trustedNumbers AND allowTrustedWithoutPin is enabled.
        val authorized = if (parsed.pin != null) {
            when (val result = pinManager.verifyPin(parsed.pin)) {
                is PinVerifyResult.Success -> true
                is PinVerifyResult.Invalid -> {
                    securityRepository.logEvent(
                        deviceId = settings.deviceId,
                        type = EventType.PIN_FAILED,
                        details = "Invalid PIN for ${parsed.type} from $sender (${result.attemptsRemaining} attempts left)",
                        sender = sender,
                        success = false
                    )
                    false
                }
                is PinVerifyResult.LockedOut -> {
                    securityRepository.logEvent(
                        deviceId = settings.deviceId,
                        type = EventType.PIN_LOCKOUT,
                        details = "PIN locked out (${result.remainingSeconds}s remaining); blocked ${parsed.type} from $sender",
                        sender = sender,
                        success = false
                    )
                    false
                }
                PinVerifyResult.NotConfigured -> false
            }
        } else {
            if (settings.allowTrustedWithoutPin && isTrusted) {
                true
            } else {
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.SMS_IGNORED_UNAUTHORIZED,
                    details = "Command ${parsed.type} rejected: missing PIN or untrusted sender $sender",
                    sender = sender,
                    success = false
                )
                false
            }
        }

        if (!authorized) return

        when (parsed.type) {
            SmsCommandType.STOLEN -> activateEmergency(
                triggerSource = "SMS:$sender",
                replyTarget = sender
            )
            SmsCommandType.STOP -> deactivateEmergency(
                source = "SMS:$sender",
                replyTarget = sender
            )
            SmsCommandType.LOCATE -> dispatchLocateReply(
                replyTarget = sender,
                source = "SMS:$sender"
            )
        }
    }

    suspend fun handleFcmCommand(command: String) {
        val settings = preferencesManager.getSettings()
        if (!settings.deviceRegistered || settings.deviceId.isBlank()) return

        when (command.uppercase().trim()) {
            "STOLEN" -> {
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.FCM_COMMAND,
                    details = "Remote STOLEN trigger received via FCM",
                    success = true
                )
                activateEmergency(triggerSource = "FCM_DASHBOARD", replyTarget = settings.ownerPhone.takeIf { it.isNotBlank() })
            }
            "STOP" -> {
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.FCM_COMMAND,
                    details = "Remote STOP trigger received via FCM",
                    success = true
                )
                deactivateEmergency(source = "FCM_DASHBOARD", replyTarget = settings.ownerPhone.takeIf { it.isNotBlank() })
            }
            "LOCATE" -> {
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.FCM_COMMAND,
                    details = "Remote LOCATE trigger received via FCM",
                    success = true
                )
                dispatchLocateReply(replyTarget = settings.ownerPhone.takeIf { it.isNotBlank() }, source = "FCM_DASHBOARD")
            }
        }
    }

    suspend fun activateEmergency(
        triggerSource: String,
        replyTarget: String? = null,
        isTestAlert: Boolean = false
    ) {
        val settings = preferencesManager.getSettings()
        preferencesManager.setEmergencyActive(true, triggerSource)

        if (settings.deviceId.isNotBlank()) {
            securityRepository.updateDeviceStatus(
                deviceId = settings.deviceId,
                status = DeviceStatus.EMERGENCY,
                battery = connectivityHelper.getBatteryPercentage(),
                networkType = connectivityHelper.getNetworkType(),
                flashlightOn = settings.flashlightEnabled,
                alarmOn = settings.alarmEnabled
            )
            securityRepository.logEvent(
                deviceId = settings.deviceId,
                type = if (isTestAlert) EventType.TEST_ALERT else EventType.EMERGENCY_ACTIVATED,
                details = "Emergency mode activated via $triggerSource",
                sender = replyTarget,
                success = true
            )
        }

        // Send SMS confirmation to sender & alert SMS to registered owner phone
        if (!replyTarget.isNullOrBlank()) {
            connectivityHelper.sendSms(replyTarget, "Security activated. Tracking started.")
        }
        val ownerPhone = settings.ownerPhone.trim()
        if (ownerPhone.isNotEmpty() &&
            SmsCommandParser.normalizePhone(ownerPhone) != SmsCommandParser.normalizePhone(replyTarget.orEmpty())
        ) {
            connectivityHelper.sendSms(
                ownerPhone,
                "ALERT: Security emergency mode activated on ${settings.deviceName} ($triggerSource)."
            )
        }

        startEmergencyServiceOrFallback(triggerSource)
    }

    suspend fun deactivateEmergency(
        source: String,
        replyTarget: String? = null
    ) {
        val settings = preferencesManager.getSettings()
        preferencesManager.setEmergencyActive(false, "")

        // Stop service
        runCatching {
            context.stopService(Intent(context, EmergencyService::class.java))
        }
        workManager.cancelUniqueWork(EmergencyFallbackWorker.WORK_NAME)

        if (settings.deviceId.isNotBlank()) {
            securityRepository.updateDeviceStatus(
                deviceId = settings.deviceId,
                status = DeviceStatus.PROTECTED,
                battery = connectivityHelper.getBatteryPercentage(),
                networkType = connectivityHelper.getNetworkType(),
                flashlightOn = false,
                alarmOn = false
            )
            securityRepository.logEvent(
                deviceId = settings.deviceId,
                type = EventType.EMERGENCY_STOPPED,
                details = "Emergency mode disarmed via $source",
                sender = replyTarget,
                success = true
            )
        }

        if (!replyTarget.isNullOrBlank()) {
            connectivityHelper.sendSms(replyTarget, "Security disarmed. Device status: PROTECTED.")
        }

        ensureProtectionServiceRunning()
    }

    fun dispatchLocateReply(replyTarget: String?, source: String) {
        val input = Data.Builder()
            .putString(LocateWorker.KEY_REPLY_TARGET, replyTarget.orEmpty())
            .putString(LocateWorker.KEY_SOURCE, source)
            .build()

        val request = OneTimeWorkRequestBuilder<LocateWorker>()
            .setInputData(input)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()

        workManager.enqueueUniqueWork(
            LocateWorker.WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun startEmergencyServiceOrFallback(triggerSource: String) {
        val serviceIntent = Intent(context, EmergencyService::class.java).apply {
            action = EmergencyService.ACTION_START_EMERGENCY
            putExtra(EmergencyService.EXTRA_TRIGGER_SOURCE, triggerSource)
        }
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
        } catch (e: Exception) {
            Log.w(TAG, "Foreground service start blocked (${e.javaClass.simpleName}); launching expedited WorkManager fallback.")
            val input = Data.Builder()
                .putString(EmergencyFallbackWorker.KEY_TRIGGER_SOURCE, triggerSource)
                .build()
            val fallbackWork = OneTimeWorkRequestBuilder<EmergencyFallbackWorker>()
                .setInputData(input)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            workManager.enqueueUniqueWork(
                EmergencyFallbackWorker.WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                fallbackWork
            )
        }
    }

    fun ensureProtectionServiceRunning() {
        if (!preferencesManager.isDeviceRegisteredSync()) return
        val hasNotifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true

        if (!hasNotifications) return
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ProtectionService::class.java)
            )
        }.onFailure {
            Log.w(TAG, "Could not start ProtectionService: ${it.message}")
        }
    }

    companion object {
        private const val TAG = "CommandDispatcher"
    }
}
