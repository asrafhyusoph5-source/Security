package com.security.app.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceStatus
import com.security.app.data.repository.SecurityRepository
import com.security.app.domain.CommandDispatcher
import com.security.app.hardware.ConnectivityHelper
import com.security.app.hardware.LocationTracker
import com.security.app.hardware.SirenController
import com.security.app.hardware.TorchController
import com.security.app.ui.permissions.PermissionHelper
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Collections
import javax.inject.Inject

/**
 * Transparent persistent foreground service displaying the "Protection active" notification,
 * maintaining the real-time Firestore remote command listener on devices/{id}/commands,
 * and sending a 60-second telemetry heartbeat to devices/{id}.
 * Never calls startForeground without location & registration preconditions on Android 14+.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@AndroidEntryPoint
class ProtectionService : Service() {

    @Inject lateinit var preferencesManager: PreferencesManager
    @Inject lateinit var securityRepository: SecurityRepository
    @Inject lateinit var commandDispatcher: CommandDispatcher
    @Inject lateinit var connectivityHelper: ConnectivityHelper
    @Inject lateinit var locationTracker: LocationTracker
    @Inject lateinit var sirenController: SirenController
    @Inject lateinit var torchController: TorchController

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var commandsJob: Job? = null
    private var heartbeatJob: Job? = null
    private var hardwareSyncJob: Job? = null
    private val inFlightCommandIds = Collections.synchronizedSet(mutableSetOf<String>())

    override fun onCreate() {
        super.onCreate()
        runCatching { SecurityNotifications.createChannels(this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!PermissionHelper.hasLocationForegroundPermission(this) ||
            !preferencesManager.isDeviceRegisteredSync()
        ) {
            Log.w(TAG, "Stopping ProtectionService: missing location permission or device registration.")
            stopSelf()
            return START_NOT_STICKY
        }

        val started = runCatching {
            val notification = SecurityNotifications.buildProtectionNotification(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    SecurityNotifications.NOTIFICATION_ID_PROTECTION,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(SecurityNotifications.NOTIFICATION_ID_PROTECTION, notification)
            }
            true
        }.getOrElse { err ->
            Log.e(TAG, "ProtectionService startForeground failed: ${err.message}", err)
            false
        }

        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }

        startRemoteCommandListener()
        startHeartbeatLoop()
        startHardwareStateSync()

        return START_STICKY
    }

    private fun startRemoteCommandListener() {
        if (commandsJob?.isActive == true) return
        commandsJob = serviceScope.launch {
            preferencesManager.settingsFlow
                .flatMapLatest { settings ->
                    if (!settings.deviceRegistered || settings.deviceId.isBlank()) {
                        flowOf(emptyList())
                    } else {
                        securityRepository.observePendingCommands(settings.deviceId)
                            .catch { err ->
                                if (err is CancellationException) throw err
                                Log.w(TAG, "Command listener error: ${err.message}")
                                emit(emptyList())
                            }
                    }
                }
                .collect { pendingCommands ->
                    val deviceId = preferencesManager.getSettings().deviceId
                    if (deviceId.isBlank()) return@collect
                    for (cmd in pendingCommands) {
                        if (inFlightCommandIds.add(cmd.id)) {
                            launch {
                                try {
                                    commandDispatcher.handleRemoteCommand(deviceId, cmd)
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (e: Exception) {
                                    Log.e(TAG, "Failed executing remote command ${cmd.id}: ${e.message}", e)
                                    runCatching {
                                        securityRepository.updateCommandStatus(
                                            deviceId = deviceId,
                                            commandId = cmd.id,
                                            status = "failed",
                                            result = e.localizedMessage ?: "Execution failed"
                                        )
                                    }
                                } finally {
                                    inFlightCommandIds.remove(cmd.id)
                                }
                            }
                        }
                    }
                }
        }
    }

    private fun startHeartbeatLoop() {
        if (heartbeatJob?.isActive == true) return
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                runCatching { pushLiveHeartbeat(includeLocation = false) }
                    .onFailure { Log.w(TAG, "Heartbeat skipped: ${it.message}") }
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    private fun startHardwareStateSync() {
        if (hardwareSyncJob?.isActive == true) return
        hardwareSyncJob = serviceScope.launch {
            combine(
                sirenController.isPlaying,
                torchController.isStrobing
            ) { sirenOn, flashOn -> sirenOn to flashOn }
                .distinctUntilChanged()
                .collect {
                    runCatching { pushLiveHeartbeat(includeLocation = false) }
                }
        }
    }

    private suspend fun pushLiveHeartbeat(includeLocation: Boolean) {
        val settings = preferencesManager.getSettings()
        if (!settings.deviceRegistered || settings.deviceId.isBlank()) return
        val location = if (includeLocation) {
            runCatching { locationTracker.getSingleBestLocation() }.getOrNull()
        } else {
            null
        }
        securityRepository.updateDeviceStatus(
            deviceId = settings.deviceId,
            status = if (settings.emergencyActive) DeviceStatus.EMERGENCY else DeviceStatus.PROTECTED,
            battery = connectivityHelper.getBatteryPercentage(),
            networkType = connectivityHelper.getNetworkType(),
            flashlightOn = torchController.isStrobing.value,
            alarmOn = sirenController.isPlaying.value,
            lastLocation = location
        )
    }

    override fun onDestroy() {
        commandsJob?.cancel()
        heartbeatJob?.cancel()
        hardwareSyncJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ProtectionService"
        private const val HEARTBEAT_INTERVAL_MS = 60_000L
    }
}
