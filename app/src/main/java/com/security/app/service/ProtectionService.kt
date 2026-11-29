package com.security.app.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.security.app.data.local.PreferencesManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Transparent persistent foreground service displaying the "Protection active" notification
 * required by anti-abuse/ethics policy so the user always knows anti-theft monitoring is armed.
 */
@AndroidEntryPoint
class ProtectionService : Service() {

    @Inject lateinit var preferencesManager: PreferencesManager

    override fun onCreate() {
        super.onCreate()
        SecurityNotifications.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = SecurityNotifications.buildProtectionNotification(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this,
                SecurityNotifications.NOTIFICATION_ID_PROTECTION,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(SecurityNotifications.NOTIFICATION_ID_PROTECTION, notification)
        }

        if (!preferencesManager.isDeviceRegisteredSync()) {
            stopSelf()
            return START_NOT_STICKY
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
