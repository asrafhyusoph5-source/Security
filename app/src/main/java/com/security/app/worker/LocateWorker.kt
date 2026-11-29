package com.security.app.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.security.app.data.local.PreferencesManager
import com.security.app.data.model.DeviceStatus
import com.security.app.data.model.EventType
import com.security.app.data.repository.SecurityRepository
import com.security.app.hardware.ConnectivityHelper
import com.security.app.hardware.LocationTracker
import com.security.app.hardware.SirenController
import com.security.app.hardware.TorchController
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Handles the "LOCATE <PIN>" SMS command, "Locate me" diagnostic, or remote LOCATE_NOW fallback:
 * obtains a single GPS/network fix, writes to Firestore if permitted, and optionally sends a single SMS reply.
 */
@HiltWorker
class LocateWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val preferencesManager: PreferencesManager,
    private val securityRepository: SecurityRepository,
    private val connectivityHelper: ConnectivityHelper,
    private val locationTracker: LocationTracker,
    private val torchController: TorchController,
    private val sirenController: SirenController
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runCatching {
            val settings = preferencesManager.getSettings()
            val sendSms = inputData.getBoolean(KEY_SEND_SMS, true)
            val useData = inputData.getBoolean(KEY_USE_DATA, true)
            val notifyDashboard = inputData.getBoolean(KEY_NOTIFY_DASHBOARD, true)
            val replyTarget = if (sendSms) {
                inputData.getString(KEY_REPLY_TARGET)
                    ?.takeIf { it.isNotBlank() }
                    ?: settings.ownerPhone.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val source = inputData.getString(KEY_SOURCE) ?: "SMS"

            val location = locationTracker.getSingleBestLocation()
            val battery = connectivityHelper.getBatteryPercentage()
            val networkType = connectivityHelper.getNetworkType()

            if (location != null) {
                if (settings.deviceId.isNotBlank() && notifyDashboard) {
                    if (useData) {
                        securityRepository.queueOrWriteLocationFix(
                            deviceId = settings.deviceId,
                            lat = location.latitude,
                            lng = location.longitude,
                            accuracy = location.accuracy,
                            speed = location.speed,
                            battery = battery,
                            networkType = networkType,
                            status = if (settings.emergencyActive) DeviceStatus.EMERGENCY else DeviceStatus.PROTECTED,
                            flashlightOn = torchController.isStrobing.value,
                            alarmOn = sirenController.isPlaying.value
                        )
                    }
                    securityRepository.logEvent(
                        deviceId = settings.deviceId,
                        type = EventType.LOCATE_REQUESTED,
                        details = "Location fix recorded (${location.latitude}, ${location.longitude}, acc=${location.accuracy.toInt()}m)",
                        sender = replyTarget ?: source,
                        success = true
                    )
                    preferencesManager.recordLastSync(location.latitude, location.longitude)
                }

                if (sendSms && !replyTarget.isNullOrBlank()) {
                    val msg = "Security Locate: https://maps.google.com/?q=${location.latitude},${location.longitude} " +
                        "(Acc: ${location.accuracy.toInt()}m, Batt: $battery%, Net: $networkType)"
                    connectivityHelper.sendSms(replyTarget, msg)
                }
            } else {
                if (settings.deviceId.isNotBlank() && notifyDashboard) {
                    securityRepository.logEvent(
                        deviceId = settings.deviceId,
                        type = EventType.LOCATE_REQUESTED,
                        details = "LOCATE requested via $source but GPS/network location unavailable",
                        sender = replyTarget ?: source,
                        success = false
                    )
                }
                if (sendSms && !replyTarget.isNullOrBlank()) {
                    val fallback = if (settings.lastKnownLat != null && settings.lastKnownLng != null) {
                        "Last known: https://maps.google.com/?q=${settings.lastKnownLat},${settings.lastKnownLng}"
                    } else {
                        "Location currently unavailable."
                    }
                    connectivityHelper.sendSms(replyTarget, "Security Locate (Batt: $battery%): $fallback")
                }
            }
            Result.success()
        }.getOrElse { err ->
            Log.e(TAG, "LocateWorker failed: ${err.message}", err)
            Result.failure()
        }
    }

    companion object {
        private const val TAG = "LocateWorker"
        const val WORK_NAME = "locate_single_work"
        const val KEY_REPLY_TARGET = "reply_target"
        const val KEY_SOURCE = "source"
        const val KEY_SEND_SMS = "send_sms"
        const val KEY_USE_DATA = "use_data"
        const val KEY_NOTIFY_DASHBOARD = "notify_dashboard"
    }
}
