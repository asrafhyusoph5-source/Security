package com.security.app.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.security.app.data.local.PreferencesManager
import com.security.app.ui.permissions.PermissionHelper
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Transparent persistent foreground service displaying the "Protection active" notification
 * so the user always knows anti-theft monitoring is armed.
 * Only runs when device registration and required location/notification permissions are granted.
 */
@AndroidEntryPoint
class ProtectionService : Service() {

    @Inject lateinit var preferencesManager: PreferencesManager

    override fun onCreate() {
        super.onCreate()
        runCatching { SecurityNotifications.createChannels(this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Never call startForeground with location type unless location permission is granted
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

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ProtectionService"
    }
}
