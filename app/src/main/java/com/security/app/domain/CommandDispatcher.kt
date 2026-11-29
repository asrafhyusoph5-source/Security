package com.security.app.domain

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.google.firebase.auth.FirebaseAuth
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceStatus
import com.security.app.data.model.EmergencyExecutionOptions
import com.security.app.data.model.EventType
import com.security.app.data.model.RemoteCommand
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.CommandConfigStore
import com.security.app.data.security.PinManager
import com.security.app.data.security.PinVerifyResult
import com.security.app.hardware.ConnectivityHelper
import com.security.app.hardware.LocationTracker
import com.security.app.hardware.SirenController
import com.security.app.hardware.TorchController
import com.security.app.service.EmergencyService
import com.security.app.service.ProtectionService
import com.security.app.service.RemoteControlStatusTracker
import com.security.app.ui.permissions.PermissionHelper
import com.security.app.worker.EmergencyFallbackWorker
import com.security.app.worker.LocateWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CommandDispatcher @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesManager: PreferencesManager,
    private val pinManager: PinManager,
    private val commandConfigStore: CommandConfigStore,
    private val securityRepository: SecurityRepository,
    private val connectivityHelper: ConnectivityHelper,
    private val locationTracker: LocationTracker,
    private val sirenController: SirenController,
    private val torchController: TorchController,
    private val firebaseAuth: FirebaseAuth,
    private val workManager: WorkManager,
    private val remoteControlStatusTracker: RemoteControlStatusTracker
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    suspend fun handleIncomingSms(sender: String, body: String) {
        val profiles = commandConfigStore.getConfig().profiles
        val parsed = SmsCommandParser.parse(body, profiles) ?: return
        val settings = preferencesManager.getSettings()
        if (!settings.deviceRegistered || settings.deviceId.isBlank() || !pinManager.hasPin()) {
            Log.w(TAG, "SMS command received before device setup completed; ignoring.")
            return
        }

        val isTrusted = SmsCommandParser.isTrustedSender(sender, settings.trustedNumbers)

        val authorized = if (parsed.pin != null) {
            when (val result = pinManager.verifyPin(parsed.pin)) {
                is PinVerifyResult.Success -> true
                is PinVerifyResult.Invalid -> {
                    securityRepository.logEvent(
                        deviceId = settings.deviceId,
                        type = EventType.PIN_FAILED,
                        details = "Invalid PIN for ${parsed.keyword} from $sender (${result.attemptsRemaining} attempts left)",
                        sender = sender,
                        success = false
                    )
                    false
                }
                is PinVerifyResult.LockedOut -> {
                    securityRepository.logEvent(
                        deviceId = settings.deviceId,
                        type = EventType.PIN_LOCKOUT,
                        details = "PIN locked out (${result.remainingSeconds}s remaining); blocked ${parsed.keyword} from $sender",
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
                    details = "Command ${parsed.keyword} rejected: missing PIN or untrusted sender $sender",
                    sender = sender,
                    success = false
                )
                false
            }
        }

        if (!authorized) return

        val profile = parsed.profile
        val sourceLabel = "SMS:$sender (${profile.keyword})"

        if (profile.isDisarmCommand) {
            deactivateEmergency(
                source = sourceLabel,
                replyTarget = if (profile.smsLocationReply || profile.role.name == "STOP") sender else null,
                notifyDashboard = profile.notifyOwnerDashboard
            )
            return
        }

        val needsContinuousService = profile.siren ||
            profile.flashlightSos ||
            profile.gpsTracking ||
            profile.lockScreenMessage

        if (needsContinuousService) {
            val execOptions = EmergencyExecutionOptions(
                siren = profile.siren,
                flashlightSos = profile.flashlightSos,
                gpsTracking = profile.gpsTracking,
                lockScreenMessage = profile.lockScreenMessage,
                smsLocationReply = profile.smsLocationReply,
                useDataIfAvailable = profile.useDataIfAvailable,
                notifyOwnerDashboard = profile.notifyOwnerDashboard
            )
            activateEmergency(
                triggerSource = sourceLabel,
                replyTarget = if (profile.smsLocationReply) sender else null,
                executionOptions = execOptions
            )
        } else {
            dispatchLocateReply(
                replyTarget = if (profile.smsLocationReply) sender else null,
                source = sourceLabel,
                sendSms = profile.smsLocationReply,
                useDataIfAvailable = profile.useDataIfAvailable,
                notifyDashboard = profile.notifyOwnerDashboard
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
                activateEmergency(
                    triggerSource = "FCM_DASHBOARD",
                    replyTarget = settings.ownerPhone.takeIf { it.isNotBlank() }
                )
            }
            "STOP" -> {
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.FCM_COMMAND,
                    details = "Remote STOP trigger received via FCM",
                    success = true
                )
                deactivateEmergency(
                    source = "FCM_DASHBOARD",
                    replyTarget = settings.ownerPhone.takeIf { it.isNotBlank() }
                )
            }
            "LOCATE" -> {
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.FCM_COMMAND,
                    details = "Remote LOCATE trigger received via FCM",
                    success = true
                )
                dispatchLocateReply(
                    replyTarget = settings.ownerPhone.takeIf { it.isNotBlank() },
                    source = "FCM_DASHBOARD"
                )
            }
        }
    }

    /**
     * Executes remote web dashboard commands from devices/{deviceId}/commands.
     * Supports case-insensitive aliases (SIREN/ALARM/SIREN_ON/OFF, FLASHLIGHT/FLASH/TORCH/FLASH_ON/OFF,
     * etc.), params.enabled/on/state/value, _ON/_OFF suffixes, toggle fallback, and 5m expiry.
     */
    suspend fun handleRemoteCommand(deviceId: String, command: RemoteCommand) {
        if (deviceId.isBlank() || command.id.isBlank()) return
        val normalizedAction = RemoteCommandParser.normalizeAction(command.action)
        val actionType = RemoteCommandParser.classifyAction(command.action)
        val createdAtMs = command.createdAt?.toDate()?.time
        if (createdAtMs != null && (System.currentTimeMillis() - createdAtMs) > MAX_REMOTE_COMMAND_AGE_MS) {
            val expiredMsg = "Ignored expired command ($normalizedAction > 5m old)."
            securityRepository.updateCommandStatus(deviceId, command.id, "expired", expiredMsg)
            remoteControlStatusTracker.recordCommand(normalizedAction, "expired", expiredMsg)
            securityRepository.logEvent(
                deviceId = deviceId,
                type = EventType.REMOTE_COMMAND,
                details = expiredMsg,
                sender = "WEB_DASHBOARD",
                success = false
            )
            return
        }

        val config = commandConfigStore.getConfig()
        when (actionType) {
            RemoteActionType.START_EMERGENCY -> {
                val options = EmergencyExecutionOptions(
                    siren = (command.params["siren"] as? Boolean) ?: true,
                    flashlightSos = (command.params["flashlightSos"] as? Boolean) ?: true,
                    gpsTracking = (command.params["gpsTracking"] as? Boolean) ?: true,
                    lockScreenMessage = (command.params["lockScreenMessage"] as? Boolean) ?: true,
                    smsLocationReply = (command.params["smsLocationReply"] as? Boolean) ?: false,
                    useDataIfAvailable = true,
                    notifyOwnerDashboard = true
                )
                activateEmergency(
                    triggerSource = "WEB_DASHBOARD",
                    replyTarget = null,
                    executionOptions = options
                )
                val result = "Emergency mode activated."
                securityRepository.updateCommandStatus(deviceId, command.id, "done", result)
                remoteControlStatusTracker.recordCommand(normalizedAction, "done", result)
                securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, result, "WEB_DASHBOARD", true)
            }

            RemoteActionType.STOP_EMERGENCY -> {
                val signedInUid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
                if (signedInUid.isNullOrBlank()) {
                    val denied = "Owner sign-in required on device to disarm remotely."
                    securityRepository.updateCommandStatus(deviceId, command.id, "failed", denied)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "failed", denied)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, denied, "WEB_DASHBOARD", false)
                    return
                }
                deactivateEmergency(source = "WEB_DASHBOARD", replyTarget = null)
                val result = "Emergency mode stopped."
                securityRepository.updateCommandStatus(deviceId, command.id, "done", result)
                remoteControlStatusTracker.recordCommand(normalizedAction, "done", result)
                securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, result, "WEB_DASHBOARD", true)
            }

            RemoteActionType.SIREN -> {
                val targetOn = RemoteCommandParser.resolveDesiredToggleState(
                    rawAction = command.action,
                    params = command.params,
                    currentState = sirenController.isPlaying.value
                )
                if (targetOn) {
                    val requestedVol = (command.params["volume"] as? Number)?.toInt()?.coerceIn(10, 100) ?: 100
                    sirenController.startSiren(requestedVol)
                    syncLiveDeviceState(deviceId)
                    val result = if (requestedVol == 100) "Siren ON (max alarm volume)" else "Siren ON ($requestedVol% alarm volume)"
                    securityRepository.updateCommandStatus(deviceId, command.id, "done", result)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "done", result)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, result, "WEB_DASHBOARD", true)
                } else {
                    sirenController.stopSiren()
                    syncLiveDeviceState(deviceId)
                    val result = "Siren OFF"
                    securityRepository.updateCommandStatus(deviceId, command.id, "done", result)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "done", result)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, result, "WEB_DASHBOARD", true)
                }
            }

            RemoteActionType.FLASHLIGHT -> {
                val targetOn = RemoteCommandParser.resolveDesiredToggleState(
                    rawAction = command.action,
                    params = command.params,
                    currentState = torchController.isStrobing.value
                )
                if (targetOn) {
                    if (!torchController.hasFlashHardware()) {
                        val result = "Flashlight hardware unavailable on this device."
                        syncLiveDeviceState(deviceId)
                        securityRepository.updateCommandStatus(deviceId, command.id, "failed", result)
                        remoteControlStatusTracker.recordCommand(normalizedAction, "failed", result)
                        securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, result, "WEB_DASHBOARD", false)
                        return
                    }
                    val useSos = RemoteCommandParser.shouldUseSosStrobe(command.params)
                    val opResult = if (useSos) {
                        torchController.startSosStrobe(config.strobeSpeedLevel)
                    } else {
                        torchController.startSteadyTorch()
                    }
                    syncLiveDeviceState(deviceId)
                    if (opResult.isSuccess) {
                        val result = if (useSos) "Flashlight SOS ON" else "Flashlight ON"
                        securityRepository.updateCommandStatus(deviceId, command.id, "done", result)
                        remoteControlStatusTracker.recordCommand(normalizedAction, "done", result)
                        securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, result, "WEB_DASHBOARD", true)
                    } else {
                        val err = opResult.exceptionOrNull()?.localizedMessage ?: "Failed turning on flashlight."
                        securityRepository.updateCommandStatus(deviceId, command.id, "failed", err)
                        remoteControlStatusTracker.recordCommand(normalizedAction, "failed", err)
                        securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, err, "WEB_DASHBOARD", false)
                    }
                } else {
                    torchController.stopSosStrobe()
                    syncLiveDeviceState(deviceId)
                    val result = "Flashlight OFF"
                    securityRepository.updateCommandStatus(deviceId, command.id, "done", result)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "done", result)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, result, "WEB_DASHBOARD", true)
                }
            }

            RemoteActionType.LOCATE_NOW -> {
                if (!PermissionHelper.hasLocationForegroundPermission(context)) {
                    val err = "Location permission missing on device."
                    securityRepository.updateCommandStatus(deviceId, command.id, "failed", err)
                    securityRepository.updateServiceError(deviceId, err)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "failed", err)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, err, "WEB_DASHBOARD", false)
                    return
                }
                val loc = locationTracker.getSingleBestLocation()
                val settings = preferencesManager.getSettings()
                val battery = connectivityHelper.getBatteryPercentage()
                val network = connectivityHelper.getNetworkType()
                if (loc != null) {
                    securityRepository.queueOrWriteLocationFix(
                        deviceId = deviceId,
                        lat = loc.latitude,
                        lng = loc.longitude,
                        accuracy = loc.accuracy,
                        speed = loc.speed,
                        battery = battery,
                        networkType = network,
                        status = if (settings.emergencyActive) DeviceStatus.EMERGENCY else DeviceStatus.PROTECTED,
                        flashlightOn = torchController.isStrobing.value,
                        alarmOn = sirenController.isPlaying.value
                    )
                    preferencesManager.recordLastSync(loc.latitude, loc.longitude)
                    val msg = String.format(
                        Locale.US,
                        "Location fix: %.5f, %.5f (±%.0fm)",
                        loc.latitude,
                        loc.longitude,
                        loc.accuracy
                    )
                    securityRepository.updateCommandStatus(deviceId, command.id, "done", msg)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "done", msg)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, msg, "WEB_DASHBOARD", true)
                } else {
                    dispatchLocateReply(
                        replyTarget = null,
                        source = "WEB_DASHBOARD:LOCATE_NOW",
                        sendSms = false,
                        useDataIfAvailable = true,
                        notifyDashboard = true
                    )
                    val msg = "GPS fix queued via background LocateWorker."
                    securityRepository.updateCommandStatus(deviceId, command.id, "done", msg)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "done", msg)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, msg, "WEB_DASHBOARD", true)
                }
            }

            RemoteActionType.SET_INTERVAL -> {
                val rawSeconds = command.params["seconds"] ?: command.params["intervalSeconds"] ?: command.params["interval"]
                val parsedSeconds = when (rawSeconds) {
                    is Number -> rawSeconds.toInt()
                    is String -> rawSeconds.toIntOrNull()
                    else -> null
                }?.coerceIn(5, 120)

                if (parsedSeconds == null) {
                    val err = "Invalid 'seconds' parameter for SET_INTERVAL."
                    securityRepository.updateCommandStatus(deviceId, command.id, "failed", err)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "failed", err)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, err, "WEB_DASHBOARD", false)
                    return
                }

                val updatedConfig = commandConfigStore.updateConfig { it.copy(gpsIntervalSeconds = parsedSeconds) }
                preferencesManager.updateFeatureToggles(trackingIntervalSeconds = parsedSeconds)
                securityRepository.syncDeviceConfig(deviceId, updatedConfig)
                val msg = "GPS tracking interval updated to ${parsedSeconds}s."
                securityRepository.updateCommandStatus(deviceId, command.id, "done", msg)
                remoteControlStatusTracker.recordCommand(normalizedAction, "done", msg)
                securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, msg, "WEB_DASHBOARD", true)
            }

            RemoteActionType.UPDATE_MESSAGE -> {
                val newMsg = (command.params["message"] as? String)?.trim().orEmpty()
                if (newMsg.isEmpty()) {
                    val err = "Empty lock-screen message rejected."
                    securityRepository.updateCommandStatus(deviceId, command.id, "failed", err)
                    remoteControlStatusTracker.recordCommand(normalizedAction, "failed", err)
                    securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, err, "WEB_DASHBOARD", false)
                    return
                }
                val safeMsg = newMsg.take(240)
                preferencesManager.updateLockScreenMessage(safeMsg)
                syncLiveDeviceState(deviceId)
                val msg = "Lock-screen return message updated."
                securityRepository.updateCommandStatus(deviceId, command.id, "done", msg)
                remoteControlStatusTracker.recordCommand(normalizedAction, "done", msg)
                securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, msg, "WEB_DASHBOARD", true)
            }

            RemoteActionType.UNKNOWN -> {
                val rawAction = command.action.ifBlank { "<empty>" }
                val err = "Unsupported command action: $rawAction | params=${command.params}"
                securityRepository.updateCommandStatus(deviceId, command.id, "failed", err)
                remoteControlStatusTracker.recordCommand(rawAction, "failed", err)
                securityRepository.logEvent(deviceId, EventType.REMOTE_COMMAND, err, "WEB_DASHBOARD", false)
            }
        }
    }

    suspend fun activateEmergency(
        triggerSource: String,
        replyTarget: String? = null,
        isTestAlert: Boolean = false,
        executionOptions: EmergencyExecutionOptions = EmergencyExecutionOptions()
    ) {
        val settings = preferencesManager.getSettings()
        preferencesManager.setEmergencyActive(
            active = true,
            triggerSource = triggerSource,
            executionOptions = executionOptions
        )

        if (settings.deviceId.isNotBlank() && executionOptions.notifyOwnerDashboard) {
            if (executionOptions.useDataIfAvailable) {
                securityRepository.updateDeviceStatus(
                    deviceId = settings.deviceId,
                    status = DeviceStatus.EMERGENCY,
                    battery = connectivityHelper.getBatteryPercentage(),
                    networkType = connectivityHelper.getNetworkType(),
                    flashlightOn = settings.flashlightEnabled && executionOptions.flashlightSos,
                    alarmOn = settings.alarmEnabled && executionOptions.siren
                )
            }
            securityRepository.logEvent(
                deviceId = settings.deviceId,
                type = if (isTestAlert) EventType.TEST_ALERT else EventType.EMERGENCY_ACTIVATED,
                details = "Emergency response triggered via $triggerSource",
                sender = replyTarget,
                success = true
            )
        }

        if (!replyTarget.isNullOrBlank() && executionOptions.smsLocationReply) {
            connectivityHelper.sendSms(replyTarget, "Security activated ($triggerSource). Tracking started.")
        }
        val ownerPhone = settings.ownerPhone.trim()
        if (executionOptions.smsLocationReply &&
            ownerPhone.isNotEmpty() &&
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
        replyTarget: String? = null,
        notifyDashboard: Boolean = true
    ) {
        val settings = preferencesManager.getSettings()
        preferencesManager.setEmergencyActive(false, "")

        sirenController.stopSiren()
        torchController.stopSosStrobe()

        runCatching {
            context.stopService(Intent(context, EmergencyService::class.java))
        }
        runCatching {
            workManager.cancelUniqueWork(EmergencyFallbackWorker.WORK_NAME)
        }

        if (settings.deviceId.isNotBlank() && notifyDashboard) {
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

    fun dispatchLocateReply(
        replyTarget: String?,
        source: String,
        sendSms: Boolean = true,
        useDataIfAvailable: Boolean = true,
        notifyDashboard: Boolean = true
    ) {
        runCatching {
            val input = Data.Builder()
                .putString(LocateWorker.KEY_REPLY_TARGET, replyTarget.orEmpty())
                .putString(LocateWorker.KEY_SOURCE, source)
                .putBoolean(LocateWorker.KEY_SEND_SMS, sendSms)
                .putBoolean(LocateWorker.KEY_USE_DATA, useDataIfAvailable)
                .putBoolean(LocateWorker.KEY_NOTIFY_DASHBOARD, notifyDashboard)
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
        }.onFailure {
            Log.e(TAG, "Failed enqueueing LocateWorker: ${it.message}", it)
        }
    }

    fun startEmergencyServiceOrFallback(triggerSource: String) {
        val canStartLocationFgs = PermissionHelper.hasLocationForegroundPermission(context)
        if (canStartLocationFgs) {
            val serviceIntent = Intent(context, EmergencyService::class.java).apply {
                action = EmergencyService.ACTION_START_EMERGENCY
                putExtra(EmergencyService.EXTRA_TRIGGER_SOURCE, triggerSource)
            }
            val started = runCatching {
                ContextCompat.startForegroundService(context, serviceIntent)
                true
            }.getOrElse { e ->
                Log.w(TAG, "Foreground service start blocked (${e.javaClass.simpleName}); using WorkManager fallback.")
                false
            }
            if (started) return
        } else {
            Log.w(TAG, "Location permission not granted; routing emergency activation through WorkManager fallback.")
        }

        runCatching {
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
        }.onFailure {
            Log.e(TAG, "EmergencyFallbackWorker enqueue failed: ${it.message}", it)
        }
    }

    fun getMissingServicePermissions(): List<String> = buildList {
        if (!PermissionHelper.hasLocationForegroundPermission(context)) {
            add("Precise Location")
        }
        if (!PermissionHelper.hasNotificationPermission(context)) {
            add("Notifications")
        }
    }

    fun ensureProtectionServiceRunning() {
        if (!preferencesManager.isDeviceRegisteredSync()) {
            remoteControlStatusTracker.setServiceRunning(false)
            return
        }
        val missing = getMissingServicePermissions()
        remoteControlStatusTracker.setMissingPermissions(missing)

        if (missing.isNotEmpty()) {
            val reason = "Missing permission(s): ${missing.joinToString(", ")}"
            remoteControlStatusTracker.setServiceRunning(false)
            remoteControlStatusTracker.setListening(false, reason)
            publishServiceErrorAsync(reason)
            return
        }

        val started = runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ProtectionService::class.java)
            )
            true
        }.getOrElse { err ->
            val reason = "ProtectionService blocked (${err.javaClass.simpleName}): ${err.localizedMessage ?: "Enable Autostart & Unrestricted battery"}"
            Log.w(TAG, reason)
            remoteControlStatusTracker.setServiceRunning(false)
            remoteControlStatusTracker.setListening(false, reason)
            publishServiceErrorAsync(reason)
            false
        }
        if (started) {
            remoteControlStatusTracker.setMissingPermissions(emptyList())
        }
    }

    private fun publishServiceErrorAsync(reason: String?) {
        val deviceId = preferencesManager.getDeviceIdSync()
        if (deviceId.isBlank()) return
        ioScope.launch {
            runCatching { securityRepository.updateServiceError(deviceId, reason) }
        }
    }

    private suspend fun syncLiveDeviceState(deviceId: String) {
        val settings = preferencesManager.getSettings()
        securityRepository.updateDeviceStatus(
            deviceId = deviceId,
            status = if (settings.emergencyActive) DeviceStatus.EMERGENCY else DeviceStatus.PROTECTED,
            battery = connectivityHelper.getBatteryPercentage(),
            networkType = connectivityHelper.getNetworkType(),
            flashlightOn = torchController.isStrobing.value,
            alarmOn = sirenController.isPlaying.value
        )
    }

    companion object {
        private const val TAG = "CommandDispatcher"
        private const val MAX_REMOTE_COMMAND_AGE_MS = 5 * 60_000L
    }
}
