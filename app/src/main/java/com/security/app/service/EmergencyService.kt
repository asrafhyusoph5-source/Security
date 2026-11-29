package com.security.app.service

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceStatus
import com.security.app.data.repository.SecurityRepository
import com.security.app.hardware.ConnectivityHelper
import com.security.app.hardware.LocationTracker
import com.security.app.hardware.SirenController
import com.security.app.hardware.TorchController
import com.security.app.ui.emergency.EmergencyLockActivity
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
 * Foreground Service (foregroundServiceType="location") executing the full anti-theft response:
 * 1. Connectivity monitor + 30s Wi-Fi retry loop + SMS location fallback if offline.
 * 2. SOS flashlight strobe (... --- ...).
 * 3. Battery-aware high-accuracy GPS tracking (10s normal, 60s when battery < 15%) + network fallback.
 * 4. Loud looping siren over USAGE_ALARM + volume-down re-raise watchdog.
 * 5. Full-screen over-lock-screen EmergencyLockActivity requiring PIN to disarm.
 */
@AndroidEntryPoint
class EmergencyService : Service() {

    @Inject lateinit var preferencesManager: PreferencesManager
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
        SecurityNotifications.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always call startForeground immediately to satisfy Android 12+/14/15 FGS contract
        startAsForeground()

        // If restarted by OS (START_STICKY with null intent), check persisted emergency flag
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

            if (settings.flashlightEnabled) {
                torchController.startSosStrobe()
            } else {
                torchController.stopSosStrobe()
            }

            if (settings.alarmEnabled) {
                sirenController.startSiren()
            } else {
                sirenController.stopSiren()
            }

            launchLockScreenActivity()
            startLocationTrackingLoop(settings.deviceId, settings.trackingIntervalSeconds)
            startConnectivityLoop(settings.deviceId, settings.ownerPhone, settings.smsFallbackEnabled)
        }

        return START_STICKY
    }

    private fun startAsForeground() {
        val notification = SecurityNotifications.buildEmergencyNotification(this)
        val hasLocation = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgType = if (hasLocation) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            ServiceCompat.startForeground(
                this,
                SecurityNotifications.NOTIFICATION_ID_EMERGENCY,
                notification,
                fgType
            )
        } else {
            startForeground(SecurityNotifications.NOTIFICATION_ID_EMERGENCY, notification)
        }
    }

    private fun startLocationTrackingLoop(deviceId: String, intervalSeconds: Int) {
        if (trackingJob?.isActive == true) return
        trackingJob = serviceScope.launch {
            locationTracker.observeLocationUpdates(intervalSeconds).collect { location ->
                val settings = preferencesManager.getSettings()
                if (!settings.emergencyActive) return@collect

                val battery = connectivityHelper.getBatteryPercentage()
                val networkType = connectivityHelper.getNetworkType()

                // Queue/write to Firestore (automatically persists offline and syncs on reconnect)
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
                preferencesManager.recordLastSync(location.latitude, location.longitude)

                // If offline and SMS fallback is enabled, send SMS location every 2 minutes
                if (networkType == "NONE" && settings.smsFallbackEnabled && settings.ownerPhone.isNotBlank()) {
                    val now = System.currentTimeMillis()
                    if (now - lastSmsFallbackEpochMs >= SMS_FALLBACK_COOLDOWN_MS) {
                        lastSmsFallbackEpochMs = now
                        val mapsUrl = "https://maps.google.com/?q=${location.latitude},${location.longitude}"
                        connectivityHelper.sendSms(
                            settings.ownerPhone,
                            "EMERGENCY LOC (Offline): $mapsUrl (Acc: ${location.accuracy.toInt()}m, Batt: $battery%)"
                        )
                    }
                }
            }
        }
    }

    private fun startConnectivityLoop(deviceId: String, ownerPhone: String, smsFallbackEnabled: Boolean) {
        if (connectivityJob?.isActive == true) return
        connectivityJob = serviceScope.launch {
            while (isActive) {
                val settings = preferencesManager.getSettings()
                if (!settings.emergencyActive) break

                if (!connectivityHelper.isOnline()) {
                    connectivityHelper.tryEnableWifiWhereAllowed()
                    // If still offline and no GPS fix triggered an SMS yet, send last known coordinates via SMS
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
                                    "EMERGENCY LOC (No Net): https://maps.google.com/?q=$lat,$lng (Batt: $battery%)"
                                )
                            }
                        }
                    }
                } else if (deviceId.isNotBlank()) {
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
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Security:EmergencyWakeLock").apply {
            setReferenceCounted(false)
            acquire(60 * 60 * 1000L) // 1 hour renewable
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
