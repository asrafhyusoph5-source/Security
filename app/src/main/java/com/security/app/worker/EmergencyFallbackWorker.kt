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
import com.security.app.ui.permissions.PermissionHelper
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
        runCatching { SecurityNotifications.createChannels(appContext) }
        val notification = SecurityNotifications.buildEmergencyNotification(
            appContext,
            "Emergency fallback active. Tap to open Emergency Lock Screen."
        )
        return if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            PermissionHelper.hasLocationForegroundPermission(appContext)
        ) {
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
        val settings = runCatching { preferencesManager.getSettings() }.getOrNull() ?: return Result.success()
        if (!settings.emergencyActive) return Result.success()

        val hasLocationPerm = PermissionHelper.hasLocationForegroundPermission(appContext)
        if (hasLocationPerm) {
            runCatching { setForeground(getForegroundInfo()) }
        }

        // Post high-priority full-screen intent notification so lock screen can appear immediately
        runCatching {
            val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify(
                SecurityNotifications.NOTIFICATION_ID_EMERGENCY,
                SecurityNotifications.buildEmergencyNotification(appContext)
            )
        }

        if (settings.flashlightEnabled) runCatching { torchController.startSosStrobe() }
        if (settings.alarmEnabled) runCatching { sirenController.startSiren() }

        // Only start EmergencyService (foregroundServiceType=location) when location permission is granted
        val serviceStarted = if (hasLocationPerm) {
            val serviceIntent = Intent(appContext, EmergencyService::class.java).apply {
                action = EmergencyService.ACTION_START_EMERGENCY
                putExtra(
                    EmergencyService.EXTRA_TRIGGER_SOURCE,
                    inputData.getString(KEY_TRIGGER_SOURCE) ?: "WORK_FALLBACK"
                )
            }
            runCatching {
                ContextCompat.startForegroundService(appContext, serviceIntent)
                true
            }.getOrElse {
                Log.w(TAG, "EmergencyService start from worker also blocked: ${it.message}")
                false
            }
        } else {
            Log.w(TAG, "Skipping EmergencyService start: location permission not granted.")
            false
        }

        // Capture & report immediate location fix even if service cannot start
        val location = if (hasLocationPerm) runCatching { locationTracker.getSingleBestLocation() }.getOrNull() else null
        val battery = runCatching { connectivityHelper.getBatteryPercentage() }.getOrDefault(100)
        val networkType = runCatching { connectivityHelper.getNetworkType() }.getOrDefault("NONE")
        if (location != null && settings.deviceId.isNotBlank()) {
            runCatching {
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
            }

            if (networkType == "NONE" && settings.smsFallbackEnabled && settings.ownerPhone.isNotBlank()) {
                runCatching {
                    connectivityHelper.sendSms(
                        settings.ownerPhone,
                        "EMERGENCY LOC (Fallback): https://maps.google.com/?q=${location.latitude},${location.longitude} (Batt: $battery%)"
                    )
                }
            }
        }

        // If EmergencyService could not run, keep fallback alive for a short cycle while emergency remains active
        if (!serviceStarted) {
            var checks = 0
            while (runCatching { preferencesManager.getSettings().emergencyActive }.getOrDefault(false) && checks < 20) {
                delay(15_000L)
                checks++
                if (PermissionHelper.hasLocationForegroundPermission(appContext)) {
                    val fix = runCatching { locationTracker.getSingleBestLocation() }.getOrNull()
                    if (fix != null && settings.deviceId.isNotBlank()) {
                        runCatching {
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
