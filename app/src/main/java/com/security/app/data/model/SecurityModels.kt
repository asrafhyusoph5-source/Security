package com.security.app.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

enum class DeviceStatus(val value: String) {
    PROTECTED("PROTECTED"),
    EMERGENCY("EMERGENCY"),
    OFFLINE("OFFLINE");

    companion object {
        fun fromValue(raw: String?): DeviceStatus =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: PROTECTED
    }
}

enum class EventType(val value: String) {
    EMERGENCY_ACTIVATED("EMERGENCY_ACTIVATED"),
    EMERGENCY_STOPPED("EMERGENCY_STOPPED"),
    LOCATE_REQUESTED("LOCATE_REQUESTED"),
    PIN_FAILED("PIN_FAILED"),
    PIN_LOCKOUT("PIN_LOCKOUT"),
    SMS_IGNORED_UNAUTHORIZED("SMS_IGNORED_UNAUTHORIZED"),
    TEST_ALERT("TEST_ALERT"),
    DEVICE_REGISTERED("DEVICE_REGISTERED"),
    SETTINGS_UPDATED("SETTINGS_UPDATED"),
    BOOT_RESTORED("BOOT_RESTORED"),
    FCM_COMMAND("FCM_COMMAND");

    companion object {
        fun fromValue(raw: String?): EventType =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: TEST_ALERT
    }
}

@Keep
@IgnoreExtraProperties
data class LastLocation(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val accuracy: Float = 0f,
    val timestamp: Timestamp? = null
) {
    fun toMap(): Map<String, Any> = buildMap {
        put("lat", lat)
        put("lng", lng)
        put("accuracy", accuracy.toDouble())
        timestamp?.let { put("timestamp", it) }
    }
}

@Keep
@IgnoreExtraProperties
data class DeviceDocument(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val name: String = "",
    val model: String = "",
    val status: String = DeviceStatus.PROTECTED.value,
    val lastLocation: LastLocation? = null,
    val lastSeen: Timestamp? = null,
    val battery: Int = 100,
    val networkType: String = "NONE",
    val flashlightOn: Boolean = false,
    val alarmOn: Boolean = false,
    val trustedNumbers: List<String> = emptyList(),
    val fcmToken: String? = null,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LocationPoint(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val accuracy: Float = 0f,
    val speed: Float = 0f,
    val timestamp: Timestamp? = null,
    val battery: Int = 100,
    val networkType: String = "NONE"
)

@Keep
@IgnoreExtraProperties
data class SecurityEvent(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val type: String = EventType.TEST_ALERT.value,
    val timestamp: Timestamp? = null,
    val details: String = "",
    val sender: String? = null,
    val success: Boolean = true
)

data class ProtectionSettings(
    val onboardingCompleted: Boolean = false,
    val deviceId: String = "",
    val deviceName: String = "",
    val deviceRegistered: Boolean = false,
    val ownerPhone: String = "",
    val trustedNumbers: List<String> = emptyList(),
    val lockScreenMessage: String = "Please contact the owner immediately to return this device.",
    val allowTrustedWithoutPin: Boolean = false,
    val flashlightEnabled: Boolean = true,
    val alarmEnabled: Boolean = true,
    val smsFallbackEnabled: Boolean = true,
    val trackingIntervalSeconds: Int = 10,
    val emergencyActive: Boolean = false,
    val emergencyTriggerSource: String = "",
    val lastSyncEpochMs: Long = 0L,
    val lastKnownLat: Double? = null,
    val lastKnownLng: Double? = null
)
