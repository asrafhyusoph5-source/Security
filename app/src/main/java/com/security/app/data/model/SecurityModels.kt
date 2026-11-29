package com.security.app.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import kotlinx.serialization.Serializable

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
    FCM_COMMAND("FCM_COMMAND"),
    REMOTE_COMMAND("REMOTE_COMMAND"),
    DUPLICATES_CLEANED("DUPLICATES_CLEANED");

    companion object {
        fun fromValue(raw: String?): EventType =
            entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: TEST_ALERT
    }
}

@Serializable
enum class BuiltInCommandRole {
    STOLEN,
    STOP,
    LOCATE,
    CUSTOM
}

@Serializable
data class CommandProfile(
    val id: String,
    val role: BuiltInCommandRole = BuiltInCommandRole.CUSTOM,
    val keyword: String,
    val enabled: Boolean = true,
    val siren: Boolean = false,
    val flashlightSos: Boolean = false,
    val gpsTracking: Boolean = false,
    val lockScreenMessage: Boolean = false,
    val smsLocationReply: Boolean = false,
    val useDataIfAvailable: Boolean = true,
    val notifyOwnerDashboard: Boolean = true,
    val isDisarmCommand: Boolean = false,
    val description: String = ""
) {
    fun toFirestoreMap(): Map<String, Any> = mapOf(
        "id" to id,
        "role" to role.name,
        "keyword" to keyword.uppercase(),
        "enabled" to enabled,
        "siren" to siren,
        "flashlightSos" to flashlightSos,
        "gpsTracking" to gpsTracking,
        "lockScreenMessage" to lockScreenMessage,
        "smsLocationReply" to smsLocationReply,
        "useDataIfAvailable" to useDataIfAvailable,
        "notifyOwnerDashboard" to notifyOwnerDashboard,
        "isDisarmCommand" to isDisarmCommand
    )
}

@Serializable
data class CommandConfig(
    val profiles: List<CommandProfile> = defaultCommandProfiles(),
    val gpsIntervalSeconds: Int = 10,
    val sirenVolumePercent: Int = 100,
    val strobeSpeedLevel: Int = 2 // 1 = Slow, 2 = Standard SOS, 3 = Rapid
) {
    fun toFirestoreConfigMap(): Map<String, Any> = mapOf(
        "gpsIntervalSeconds" to gpsIntervalSeconds.coerceIn(5, 120),
        "sirenVolumePercent" to sirenVolumePercent.coerceIn(10, 100),
        "strobeSpeedLevel" to strobeSpeedLevel.coerceIn(1, 3),
        "profiles" to profiles.map { it.toFirestoreMap() }
    )

    companion object {
        fun defaultCommandProfiles(): List<CommandProfile> = listOf(
            CommandProfile(
                id = "default_stolen",
                role = BuiltInCommandRole.STOLEN,
                keyword = "STOLEN",
                enabled = true,
                siren = true,
                flashlightSos = true,
                gpsTracking = true,
                lockScreenMessage = true,
                smsLocationReply = true,
                useDataIfAvailable = true,
                notifyOwnerDashboard = true,
                isDisarmCommand = false,
                description = "Full anti-theft response: siren, SOS flash, 10s GPS & lock screen"
            ),
            CommandProfile(
                id = "default_stop",
                role = BuiltInCommandRole.STOP,
                keyword = "STOP",
                enabled = true,
                siren = false,
                flashlightSos = false,
                gpsTracking = false,
                lockScreenMessage = false,
                smsLocationReply = false,
                useDataIfAvailable = true,
                notifyOwnerDashboard = true,
                isDisarmCommand = true,
                description = "Disarms siren, strobe & tracking and restores PROTECTED status"
            ),
            CommandProfile(
                id = "default_locate",
                role = BuiltInCommandRole.LOCATE,
                keyword = "LOCATE",
                enabled = true,
                siren = false,
                flashlightSos = false,
                gpsTracking = false,
                lockScreenMessage = false,
                smsLocationReply = true,
                useDataIfAvailable = true,
                notifyOwnerDashboard = true,
                isDisarmCommand = false,
                description = "Silent one-shot location fix via dashboard & SMS without alarm"
            )
        )

        fun presetTemplates(): List<CommandProfile> = listOf(
            CommandProfile(
                id = "preset_alarm",
                role = BuiltInCommandRole.CUSTOM,
                keyword = "ALARM",
                enabled = true,
                siren = true,
                flashlightSos = false,
                gpsTracking = false,
                lockScreenMessage = true,
                smsLocationReply = false,
                useDataIfAvailable = true,
                notifyOwnerDashboard = true,
                description = "Siren-only deterrent & PIN lock screen"
            ),
            CommandProfile(
                id = "preset_flash",
                role = BuiltInCommandRole.CUSTOM,
                keyword = "FLASH",
                enabled = true,
                siren = false,
                flashlightSos = true,
                gpsTracking = false,
                lockScreenMessage = false,
                smsLocationReply = false,
                useDataIfAvailable = true,
                notifyOwnerDashboard = true,
                description = "SOS flashlight strobe only (no siren)"
            ),
            CommandProfile(
                id = "preset_silent",
                role = BuiltInCommandRole.CUSTOM,
                keyword = "SILENT",
                enabled = true,
                siren = false,
                flashlightSos = false,
                gpsTracking = true,
                lockScreenMessage = false,
                smsLocationReply = true,
                useDataIfAvailable = true,
                notifyOwnerDashboard = true,
                description = "Silent continuous GPS tracking without siren, strobe or lock screen"
            ),
            CommandProfile(
                id = "preset_wipealert",
                role = BuiltInCommandRole.CUSTOM,
                keyword = "WIPEALERT",
                enabled = true,
                siren = true,
                flashlightSos = true,
                gpsTracking = true,
                lockScreenMessage = true,
                smsLocationReply = true,
                useDataIfAvailable = true,
                notifyOwnerDashboard = true,
                description = "High-priority lock-screen warning, tracking & owner dashboard alert"
            )
        )
    }
}

@Serializable
data class EmergencyExecutionOptions(
    val siren: Boolean = true,
    val flashlightSos: Boolean = true,
    val gpsTracking: Boolean = true,
    val lockScreenMessage: Boolean = true,
    val smsLocationReply: Boolean = true,
    val useDataIfAvailable: Boolean = true,
    val notifyOwnerDashboard: Boolean = true
)

@Keep
@IgnoreExtraProperties
data class LastLocation(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val accuracy: Float = 0f,
    val timestamp: Timestamp? = null
)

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
    val serviceError: String? = null,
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

@Keep
@IgnoreExtraProperties
data class RemoteCommand(
    @DocumentId val id: String = "",
    val action: String = "",
    val params: Map<String, Any?> = emptyMap(),
    val createdAt: Timestamp? = null,
    val status: String = "pending",
    val result: String? = null
)

data class ProtectionSettings(
    val onboardingCompleted: Boolean = false,
    val setupComplete: Boolean = false,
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
