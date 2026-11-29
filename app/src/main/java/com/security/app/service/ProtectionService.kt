package com.security.app.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import com.google.firebase.auth.FirebaseAuth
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import javax.inject.Inject

/**
 * Persistent foreground service displaying the "Protection active" notification,
 * maintaining the real-time Firestore snapshot listener on devices/{id}/commands (where status == "pending"),
 * automatically reconnecting on network restoration, auth changes, or listener errors,
 * and sending a 60-second telemetry heartbeat to devices/{id}.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@AndroidEntryPoint
class ProtectionService : Service() {

    @Inject lateinit var preferencesManager: PreferencesManager
    @Inject lateinit var securityRepository: SecurityRepository
    @Inject lateinit var commandDispatcher: CommandDispatcher
    @Inject lateinit var connectivityHelper: ConnectivityHelper
    @Inject lateinit var connectivityManager: ConnectivityManager
    @Inject lateinit var firebaseAuth: FirebaseAuth
    @Inject lateinit var locationTracker: LocationTracker
    @Inject lateinit var sirenController: SirenController
    @Inject lateinit var torchController: TorchController
    @Inject lateinit var remoteControlStatusTracker: RemoteControlStatusTracker

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var commandsJob: Job? = null
    private var heartbeatJob: Job? = null
    private var hardwareSyncJob: Job? = null
    private val restartSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    private val inFlightCommandIds = Collections.synchronizedSet(mutableSetOf<String>())

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var authStateListener: FirebaseAuth.AuthStateListener? = null
    private var hardwareWakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        runCatching { SecurityNotifications.createChannels(this) }
        registerNetworkAndAuthWatchers()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val missingPerms = commandDispatcher.getMissingServicePermissions()
        remoteControlStatusTracker.setMissingPermissions(missingPerms)

        if (!PermissionHelper.hasLocationForegroundPermission(this) ||
            !preferencesManager.isDeviceRegisteredSync()
        ) {
            val reason = if (!preferencesManager.isDeviceRegisteredSync()) {
                "Device setup not completed."
            } else {
                "Missing permission(s): ${missingPerms.joinToString(", ")}"
            }
            Log.w(TAG, "Stopping ProtectionService: $reason")
            remoteControlStatusTracker.setServiceRunning(false)
            remoteControlStatusTracker.setListening(false, reason)
            serviceScope.launch {
                val devId = preferencesManager.getDeviceIdSync()
                if (devId.isNotBlank()) {
                    securityRepository.updateServiceError(devId, reason)
                }
            }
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
            val reason = "startForeground failed (${err.javaClass.simpleName}): ${err.localizedMessage}"
            Log.e(TAG, reason, err)
            remoteControlStatusTracker.setServiceRunning(false)
            remoteControlStatusTracker.setListening(false, reason)
            serviceScope.launch {
                val devId = preferencesManager.getDeviceIdSync()
                if (devId.isNotBlank()) {
                    securityRepository.updateServiceError(devId, reason)
                }
            }
            false
        }

        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }

        remoteControlStatusTracker.setServiceRunning(true)
        if (missingPerms.isNotEmpty()) {
            val warn = "Missing permission(s): ${missingPerms.joinToString(", ")}"
            serviceScope.launch {
                val devId = preferencesManager.getDeviceIdSync()
                if (devId.isNotBlank()) securityRepository.updateServiceError(devId, warn)
            }
        } else {
            serviceScope.launch {
                val devId = preferencesManager.getDeviceIdSync()
                if (devId.isNotBlank()) securityRepository.updateServiceError(devId, null)
            }
        }

        startRemoteCommandListener()
        startHeartbeatLoop()
        startHardwareStateSync()
        restartSignal.tryEmit(Unit)

        return START_STICKY
    }

    private fun registerNetworkAndAuthWatchers() {
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    Log.d(TAG, "Network available — restarting command listener & pushing heartbeat")
                    restartSignal.tryEmit(Unit)
                    serviceScope.launch {
                        runCatching { pushLiveHeartbeat(includeLocation = false) }
                    }
                }
            }
            connectivityManager.registerNetworkCallback(request, callback)
            networkCallback = callback
        }.onFailure {
            Log.w(TAG, "Could not register NetworkCallback: ${it.message}")
        }

        runCatching {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                if (auth.currentUser != null) {
                    restartSignal.tryEmit(Unit)
                } else {
                    remoteControlStatusTracker.setListening(false, "Owner signed out")
                }
            }
            firebaseAuth.addAuthStateListener(listener)
            authStateListener = listener
        }.onFailure {
            Log.w(TAG, "Could not register AuthStateListener: ${it.message}")
        }
    }

    private fun startRemoteCommandListener() {
        if (commandsJob?.isActive == true) return
        commandsJob = serviceScope.launch {
            while (isActive) {
                var listenerFailed = false
                try {
                    preferencesManager.settingsFlow
                        .flatMapLatest { settings ->
                            val uid = runCatching { firebaseAuth.currentUser?.uid }.getOrNull()
                            if (!settings.deviceRegistered || settings.deviceId.isBlank() || uid.isNullOrBlank()) {
                                remoteControlStatusTracker.setListening(
                                    false,
                                    if (uid.isNullOrBlank()) "Waiting for signed-in session" else "Device not registered"
                                )
                                flowOf(emptyList())
                            } else {
                                securityRepository.observePendingCommands(settings.deviceId)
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
                                            val errMsg = e.localizedMessage ?: "Execution failed"
                                            Log.e(TAG, "Failed executing remote command ${cmd.id}: $errMsg", e)
                                            remoteControlStatusTracker.recordCommand(cmd.action, "failed", errMsg)
                                            runCatching {
                                                securityRepository.updateCommandStatus(
                                                    deviceId = deviceId,
                                                    commandId = cmd.id,
                                                    status = "failed",
                                                    result = errMsg
                                                )
                                            }
                                        } finally {
                                            inFlightCommandIds.remove(cmd.id)
                                        }
                                    }
                                }
                            }
                        }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    listenerFailed = true
                    val errMsg = t.localizedMessage ?: t.javaClass.simpleName
                    Log.w(TAG, "Command listener disconnected ($errMsg); scheduling restart")
                    remoteControlStatusTracker.setListening(false, errMsg)
                    val devId = preferencesManager.getDeviceIdSync()
                    if (devId.isNotBlank()) {
                        runCatching {
                            securityRepository.updateServiceError(devId, "Listener error: $errMsg")
                        }
                    }
                }

                if (!isActive) break
                val waitMs = if (listenerFailed) RETRY_DELAY_MS else 15_000L
                withTimeoutOrNull(waitMs) {
                    restartSignal.first()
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
                .collect { (sirenOn, flashOn) ->
                    updateHardwareWakeLock(sirenOn || flashOn)
                    runCatching { pushLiveHeartbeat(includeLocation = false) }
                }
        }
    }

    private fun updateHardwareWakeLock(keepAwake: Boolean) {
        runCatching {
            if (keepAwake) {
                if (hardwareWakeLock?.isHeld == true) return
                val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
                hardwareWakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "Security:ProtectionHardwareWakeLock"
                ).apply {
                    setReferenceCounted(false)
                    acquire(60 * 60 * 1000L)
                }
            } else {
                if (hardwareWakeLock?.isHeld == true) hardwareWakeLock?.release()
            }
        }.onFailure {
            Log.w(TAG, "Hardware WakeLock update failed: ${it.message}")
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
        networkCallback?.let { cb ->
            runCatching { connectivityManager.unregisterNetworkCallback(cb) }
        }
        authStateListener?.let { listener ->
            runCatching { firebaseAuth.removeAuthStateListener(listener) }
        }
        commandsJob?.cancel()
        heartbeatJob?.cancel()
        hardwareSyncJob?.cancel()
        updateHardwareWakeLock(false)
        remoteControlStatusTracker.setServiceRunning(false)
        remoteControlStatusTracker.setListening(false, "Service stopped")
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ProtectionService"
        private const val HEARTBEAT_INTERVAL_MS = 60_000L
        private const val RETRY_DELAY_MS = 5_000L
    }
}
