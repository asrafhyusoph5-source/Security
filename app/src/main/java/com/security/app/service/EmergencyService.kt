package com.security.app.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceStatus
import com.security.app.data.model.EmergencyExecutionOptions
import com.security.app.data.repository.SecurityRepository
import com.security.app.data.security.CommandConfigStore
import com.security.app.hardware.ConnectivityHelper
import com.security.app.hardware.LocationTracker
import com.security.app.hardware.SirenController
import com.security.app.hardware.TorchController
import com.security.app.ui.emergency.EmergencyLockActivity
import com.security.app.ui.permissions.PermissionHelper
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground Service (foregroundServiceType="location") executing the active emergency response.
 * Applies per-command EmergencyExecutionOptions and CommandConfig sliders (GPS interval, siren volume,
 * SOS strobe speed), and verifies location permission before calling startForeground on Android 14+.
 */
@AndroidEntryPoint
class EmergencyService : Service() {

    @Inject lateinit var preferencesManager: PreferencesManager
    @Inject lateinit var commandConfigStore: CommandConfigStore
    @Inject lateinit var securityRepository: SecurityRepository
    @Inject lateinit var connectivityHelper: ConnectivityHelper
    @Inject lateinit var locationTracker: LocationTracker
    @Inject lateinit var torchController: TorchController
    @Inject lateinit var sirenController: SirenController

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var trackingJob: Job? = null
    private var connectivityJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastSmsFallbackEpochMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        runCatching { SecurityNotifications.createChannels(this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!PermissionHelper.hasLocationForegroundPermission(this)) {
            Log.e(TAG, "Cannot start location foreground service without location permission.")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!startAsForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent == null && !preferencesManager.isEmergencyActiveSync()) {
            stopSelf()
            return START_NOT_STICKY
        }

        acquirePartialWakeLock()

        serviceScope.launch {
            val settings = preferencesManager.getSettings()
            if (!settings.emergencyActive) {
                stopEmergencyResponse()
                stopSelf()
                return@launch
            }

            val execOptions = preferencesManager.getEmergencyExecutionOptionsSync()
            val config = commandConfigStore.getConfig()

            if (settings.flashlightEnabled && execOptions.flashlightSos) {
                torchController.startSosStrobe(config.strobeSpeedLevel)
            } else {
                torchController.stopSosStrobe()
            }

            if (settings.alarmEnabled && execOptions.siren) {
                sirenController.startSiren(config.sirenVolumePercent)
            } else {
                sirenController.stopSiren()
            }

            if (execOptions.lockScreenMessage) {
                launchLockScreenActivity()
            }

            if (execOptions.gpsTracking) {
                val intervalSec = config.gpsIntervalSeconds.coerceIn(5, 120)
                startLocationTrackingLoop(settings.deviceId, intervalSec, execOptions)
            } else {
                trackingJob?.cancel()
            }

            startConnectivityLoop(
                deviceId = settings.deviceId,
                ownerPhone = settings.ownerPhone,
                smsFallbackEnabled = settings.smsFallbackEnabled && execOptions.smsLocationReply,
                execOptions = execOptions
            )
        }

        return START_STICKY
    }

    private fun startAsForeground(): Boolean {
        return runCatching {
            val notification = SecurityNotifications.buildEmergencyNotification(this)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    SecurityNotifications.NOTIFICATION_ID_EMERGENCY,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(SecurityNotifications.NOTIFICATION_ID_EMERGENCY, notification)
            }
            true
        }.getOrElse { err ->
            Log.e(TAG, "EmergencyService startForeground failed: ${err.message}", err)
            false
        }
    }

    private fun startLocationTrackingLoop(
        deviceId: String,
        intervalSeconds: Int,
        execOptions: EmergencyExecutionOptions
    ) {
        trackingJob?.cancel()
        trackingJob = serviceScope.launch {
            locationTracker.observeLocationUpdates(intervalSeconds).collect { location ->
                val settings = preferencesManager.getSettings()
                if (!settings.emergencyActive) return@collect

                val battery = connectivityHelper.getBatteryPercentage()
                val networkType = connectivityHelper.getNetworkType()

                if (execOptions.useDataIfAvailable && execOptions.notifyOwnerDashboard) {
                    securityRepository.queueOrWriteLocationFix(
                        deviceId = deviceId,
                        lat = location.latitude,
                        lng = location.longitude,
                        accuracy = location.accuracy,
                        speed = location.speed,
                        battery = battery,
                        networkType = networkType,
                        status = DeviceStatus.EMERGENCY,
                        flashlightOn = torchController.isStrobing.value,
                        alarmOn = sirenController.isPlaying.value
                    )
                }
                preferencesManager.recordLastSync(location.latitude, location.longitude)

                val shouldSendSms = settings.smsFallbackEnabled &&
                    execOptions.smsLocationReply &&
                    settings.ownerPhone.isNotBlank() &&
                    (networkType == "NONE" || !execOptions.useDataIfAvailable)

                if (shouldSendSms) {
                    val now = System.currentTimeMillis()
                    if (now - lastSmsFallbackEpochMs >= SMS_FALLBACK_COOLDOWN_MS) {
                        lastSmsFallbackEpochMs = now
                        val mapsUrl = "https://maps.google.com/?q=${location.latitude},${location.longitude}"
                        connectivityHelper.sendSms(
                            settings.ownerPhone,
                            "EMERGENCY LOC: $mapsUrl (Acc: ${location.accuracy.toInt()}m, Batt: $battery%)"
                        )
                    }
                }
            }
        }
    }

    private fun startConnectivityLoop(
        deviceId: String,
        ownerPhone: String,
        smsFallbackEnabled: Boolean,
        execOptions: EmergencyExecutionOptions
    ) {
        connectivityJob?.cancel()
        connectivityJob = serviceScope.launch {
            while (isActive) {
                val settings = preferencesManager.getSettings()
                if (!settings.emergencyActive) break

                if (!connectivityHelper.isOnline() || !execOptions.useDataIfAvailable) {
                    if (execOptions.useDataIfAvailable) {
                        connectivityHelper.tryEnableWifiWhereAllowed()
                    }
                    if (smsFallbackEnabled && ownerPhone.isNotBlank()) {
                        val now = System.currentTimeMillis()
                        if (now - lastSmsFallbackEpochMs >= SMS_FALLBACK_COOLDOWN_MS) {
                            val fallbackLoc = locationTracker.getSingleBestLocation()
                            val lat = fallbackLoc?.latitude ?: settings.lastKnownLat
                            val lng = fallbackLoc?.longitude ?: settings.lastKnownLng
                            if (lat != null && lng != null) {
                                lastSmsFallbackEpochMs = now
                                val battery = connectivityHelper.getBatteryPercentage()
                                connectivityHelper.sendSms(
                                    ownerPhone,
                                    "EMERGENCY LOC (SMS Fallback): https://maps.google.com/?q=$lat,$lng (Batt: $battery%)"
                                )
                            }
                        }
                    }
                } else if (deviceId.isNotBlank() && execOptions.notifyOwnerDashboard) {
                    securityRepository.updateDeviceStatus(
                        deviceId = deviceId,
                        status = DeviceStatus.EMERGENCY,
                        battery = connectivityHelper.getBatteryPercentage(),
                        networkType = connectivityHelper.getNetworkType(),
                        flashlightOn = torchController.isStrobing.value,
                        alarmOn = sirenController.isPlaying.value
                    )
                }
                delay(30_000L)
            }
        }
    }

    private fun launchLockScreenActivity() {
        runCatching {
            val activityIntent = Intent(this, EmergencyLockActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(activityIntent)
        }.onFailure {
            Log.w(TAG, "Direct activity start restricted; full-screen notification remains active: ${it.message}")
        }
    }

    private fun acquirePartialWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Security:EmergencyWakeLock").apply {
                setReferenceCounted(false)
                acquire(60 * 60 * 1000L)
            }
        }.onFailure {
            Log.w(TAG, "Failed acquiring wake lock: ${it.message}")
        }
    }

    private fun stopEmergencyResponse() {
        trackingJob?.cancel()
        connectivityJob?.cancel()
        torchController.stopSosStrobe()
        sirenController.stopSiren()
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
    }

    override fun onDestroy() {
        stopEmergencyResponse()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "EmergencyService"
        const val ACTION_START_EMERGENCY = "com.security.app.ACTION_START_EMERGENCY"
        const val EXTRA_TRIGGER_SOURCE = "extra_trigger_source"
        private const val SMS_FALLBACK_COOLDOWN_MS = 120_000L
    }
}
