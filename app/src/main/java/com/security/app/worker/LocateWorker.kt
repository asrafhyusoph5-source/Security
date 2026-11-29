package com.security.app.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceStatus
import com.security.app.data.model.EventType
import com.security.app.data.repository.SecurityRepository
import com.security.app.hardware.ConnectivityHelper
import com.security.app.hardware.LocationTracker
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Handles the "LOCATE <PIN>" command: obtains a single GPS/network fix, logs it to Firestore,
 * and sends a single SMS reply with a Google Maps link without triggering the siren or strobe.
 */
@HiltWorker
class LocateWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository,
    private val connectivityHelper: ConnectivityHelper,
    private val locationTracker: LocationTracker
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val settings = preferencesManager.getSettings()
        val replyTarget = inputData.getString(KEY_REPLY_TARGET)
            ?.takeIf { it.isNotBlank() }
            ?: settings.ownerPhone.takeIf { it.isNotBlank() }
        val source = inputData.getString(KEY_SOURCE) ?: "SMS"

        val location = locationTracker.getSingleBestLocation()
        val battery = connectivityHelper.getBatteryPercentage()
        val networkType = connectivityHelper.getNetworkType()

        if (location != null) {
            if (settings.deviceId.isNotBlank()) {
                securityRepository.queueOrWriteLocationFix(
                    deviceId = settings.deviceId,
                    lat = location.latitude,
                    lng = location.longitude,
                    accuracy = location.accuracy,
                    speed = location.speed,
                    battery = battery,
                    networkType = networkType,
                    status = if (settings.emergencyActive) DeviceStatus.EMERGENCY else DeviceStatus.PROTECTED,
                    flashlightOn = false,
                    alarmOn = false
                )
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.LOCATE_REQUESTED,
                    details = "Location reply sent (${location.latitude}, ${location.longitude}, acc=${location.accuracy.toInt()}m)",
                    sender = replyTarget,
                    success = true
                )
                preferencesManager.recordLastSync(location.latitude, location.longitude)
            }

            if (!replyTarget.isNullOrBlank()) {
                val msg = "Security Locate: https://maps.google.com/?q=${location.latitude},${location.longitude} " +
                    "(Acc: ${location.accuracy.toInt()}m, Batt: $battery%, Net: $networkType)"
                connectivityHelper.sendSms(replyTarget, msg)
            }
        } else {
            if (settings.deviceId.isNotBlank()) {
                securityRepository.logEvent(
                    deviceId = settings.deviceId,
                    type = EventType.LOCATE_REQUESTED,
                    details = "LOCATE requested via $source but GPS/network location unavailable",
                    sender = replyTarget,
                    success = false
                )
            }
            if (!replyTarget.isNullOrBlank()) {
                val fallback = if (settings.lastKnownLat != null && settings.lastKnownLng != null) {
                    "Last known: https://maps.google.com/?q=${settings.lastKnownLat},${settings.lastKnownLng}"
                } else {
                    "Location currently unavailable."
                }
                connectivityHelper.sendSms(replyTarget, "Security Locate (Batt: $battery%): $fallback")
            }
        }

        return Result.success()
    }

    companion object {
        const val WORK_NAME = "locate_single_work"
        const val KEY_REPLY_TARGET = "reply_target"
        const val KEY_SOURCE = "source"
    }
}
