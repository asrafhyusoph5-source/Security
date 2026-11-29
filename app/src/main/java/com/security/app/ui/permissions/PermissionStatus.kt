package com.security.app.ui.permissions

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

data class PermissionChecklist(
    val smsReceive: Boolean = false,
    val smsSend: Boolean = false,
    val fineLocation: Boolean = false,
    val backgroundLocation: Boolean = false,
    val notifications: Boolean = false,
    val camera: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val drawOverApps: Boolean = false,
    val dndAccess: Boolean = false
) {
    val coreGrantedCount: Int
        get() = listOf(
            smsReceive && smsSend,
            fineLocation,
            backgroundLocation,
            notifications,
            camera,
            batteryOptimizationIgnored,
            drawOverApps,
            dndAccess
        ).count { it }

    val totalSteps: Int = 8

    val allCriticalGranted: Boolean
        get() = smsReceive && smsSend && fineLocation && notifications && camera

    val allRecommendedGranted: Boolean
        get() = coreGrantedCount == totalSteps
}

object PermissionHelper {

    fun checkAll(context: Context): PermissionChecklist {
        val smsReceive = hasPerm(context, Manifest.permission.RECEIVE_SMS)
        val smsSend = hasPerm(context, Manifest.permission.SEND_SMS)
        val fineLoc = hasPerm(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val bgLoc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            hasPerm(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            fineLoc
        }
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPerm(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
        val camera = hasPerm(context, Manifest.permission.CAMERA)

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) == true

        val drawOverApps = Settings.canDrawOverlays(context)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        val dndAccess = nm?.isNotificationPolicyAccessGranted == true

        return PermissionChecklist(
            smsReceive = smsReceive,
            smsSend = smsSend,
            fineLocation = fineLoc,
            backgroundLocation = bgLoc,
            notifications = notifications,
            camera = camera,
            batteryOptimizationIgnored = batteryIgnored,
            drawOverApps = drawOverApps,
            dndAccess = dndAccess
        )
    }

    private fun hasPerm(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun batteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun overlayPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun dndAccessIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    fun appDetailsSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
}
