package com.security.app.worker

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceStatus
import com.security.app.data.repository.SecurityRepository
import com.security.app.hardware.ConnectivityHelper
import com.security.app.hardware.LocationTracker
import com.security.app.hardware.SirenController
import com.security.app.hardware.TorchController
import com.security.app.service.EmergencyService
import com.security.app.service.SecurityNotifications
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.delay

/**
 * Expedited WorkManager fallback executed when Android 12+/14/15 background start restrictions
 * prevent EmergencyService from starting directly inside SmsCommandReceiver.
 */
@HiltWorker
class EmergencyFallbackWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository,
    private val connectivityHelper: ConnectivityHelper,
    private val locationTracker: LocationTracker,
    private val torchController: TorchController,
    private val sirenController: SirenController
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        SecurityNotifications.createChannels(appContext)
        val notification = SecurityNotifications.buildEmergencyNotification(
            appContext,
            "Emergency fallback active. Tap to open Emergency Lock Screen."
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                SecurityNotifications.NOTIFICATION_ID_EMERGENCY,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            ForegroundInfo(SecurityNotifications.NOTIFICATION_ID_EMERGENCY, notification)
        }
    }

    override suspend fun doWork(): Result {
        val settings = preferencesManager.getSettings()
        if (!settings.emergencyActive) return Result.success()

        runCatching { setForeground(getForegroundInfo()) }

        // Post high-priority full-screen intent notification so lock screen can appear immediately
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(
            SecurityNotifications.NOTIFICATION_ID_EMERGENCY,
            SecurityNotifications.buildEmergencyNotification(appContext)
        )

        if (settings.flashlightEnabled) torchController.startSosStrobe()
        if (settings.alarmEnabled) sirenController.startSiren()

        // Try starting full EmergencyService now that expedited worker is running
        val serviceIntent = Intent(appContext, EmergencyService::class.java).apply {
            action = EmergencyService.ACTION_START_EMERGENCY
            putExtra(
                EmergencyService.EXTRA_TRIGGER_SOURCE,
                inputData.getString(KEY_TRIGGER_SOURCE) ?: "WORK_FALLBACK"
            )
        }
        val serviceStarted = runCatching {
            ContextCompat.startForegroundService(appContext, serviceIntent)
            true
        }.getOrElse {
            Log.w(TAG, "EmergencyService start from worker also blocked: ${it.message}")
            false
        }

        // Capture & report immediate location fix even if service cannot start
        val location = locationTracker.getSingleBestLocation()
        val battery = connectivityHelper.getBatteryPercentage()
        val networkType = connectivityHelper.getNetworkType()
        if (location != null && settings.deviceId.isNotBlank()) {
            securityRepository.queueOrWriteLocationFix(
                deviceId = settings.deviceId,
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

            if (networkType == "NONE" && settings.smsFallbackEnabled && settings.ownerPhone.isNotBlank()) {
                connectivityHelper.sendSms(
                    settings.ownerPhone,
                    "EMERGENCY LOC (Fallback): https://maps.google.com/?q=${location.latitude},${location.longitude} (Batt: $battery%)"
                )
            }
        }

        // If EmergencyService could not run, keep fallback alive for a short cycle while emergency remains active
        if (!serviceStarted) {
            var checks = 0
            while (preferencesManager.getSettings().emergencyActive && checks < 20) {
                delay(15_000L)
                checks++
                val fix = locationTracker.getSingleBestLocation()
                if (fix != null && settings.deviceId.isNotBlank()) {
                    securityRepository.queueOrWriteLocationFix(
                        deviceId = settings.deviceId,
                        lat = fix.latitude,
                        lng = fix.longitude,
                        accuracy = fix.accuracy,
                        speed = fix.speed,
                        battery = connectivityHelper.getBatteryPercentage(),
                        networkType = connectivityHelper.getNetworkType(),
                        status = DeviceStatus.EMERGENCY,
                        flashlightOn = torchController.isStrobing.value,
                        alarmOn = sirenController.isPlaying.value
                    )
                }
            }
        }

        return Result.success()
    }

    companion object {
        private const val TAG = "EmergencyFallbackWorker"
        const val WORK_NAME = "emergency_fallback_work"
        const val KEY_TRIGGER_SOURCE = "trigger_source"
    }
}
