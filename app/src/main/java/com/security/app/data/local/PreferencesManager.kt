package com.security.app.data.local

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.security.app.data.model.EmergencyExecutionOptions
import com.security.app.data.model.ProtectionSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.securityDataStore: DataStore<Preferences> by preferencesDataStore(name = "security_prefs")

@Singleton
class PreferencesManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // Synchronous mirror for boot & service crash recovery before async DataStore collects
    private val syncBootPrefs by lazy {
        context.getSharedPreferences("security_boot_state", Context.MODE_PRIVATE)
    }

    val settingsFlow: Flow<ProtectionSettings> = context.securityDataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            val storedDeviceId = prefs[KEY_DEVICE_ID]?.takeIf { it.isNotBlank() }
                ?: syncBootPrefs.getString(SYNC_KEY_DEVICE_ID, null).orEmpty()
            val registered = prefs[KEY_DEVICE_REGISTERED] ?: syncBootPrefs.getBoolean(SYNC_KEY_REGISTERED, false)
            val setupDone = prefs[KEY_SETUP_COMPLETE] ?: syncBootPrefs.getBoolean(SYNC_KEY_SETUP_COMPLETE, registered)
            ProtectionSettings(
                onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
                setupComplete = setupDone,
                deviceId = storedDeviceId,
                deviceName = prefs[KEY_DEVICE_NAME] ?: defaultDeviceName(),
                deviceRegistered = registered,
                ownerPhone = prefs[KEY_OWNER_PHONE].orEmpty(),
                trustedNumbers = decodeTrustedNumbers(prefs[KEY_TRUSTED_NUMBERS].orEmpty()),
                lockScreenMessage = prefs[KEY_LOCK_MESSAGE]
                    ?: "Please contact the owner immediately to return this device.",
                allowTrustedWithoutPin = prefs[KEY_ALLOW_TRUSTED_WITHOUT_PIN] ?: false,
                flashlightEnabled = prefs[KEY_FLASHLIGHT_ENABLED] ?: true,
                alarmEnabled = prefs[KEY_ALARM_ENABLED] ?: true,
                smsFallbackEnabled = prefs[KEY_SMS_FALLBACK_ENABLED] ?: true,
                trackingIntervalSeconds = prefs[KEY_TRACKING_INTERVAL_SEC] ?: 10,
                emergencyActive = prefs[KEY_EMERGENCY_ACTIVE] ?: false,
                emergencyTriggerSource = prefs[KEY_EMERGENCY_SOURCE].orEmpty(),
                lastSyncEpochMs = prefs[KEY_LAST_SYNC_MS] ?: 0L,
                lastKnownLat = prefs[KEY_LAST_LAT],
                lastKnownLng = prefs[KEY_LAST_LNG]
            )
        }

    suspend fun getSettings(): ProtectionSettings = settingsFlow.first()

    /**
     * Generates and persists a deterministic deviceId derived from SHA-256(ANDROID_ID + packageName)
     * so reinstalling or re-running setup updates the same Firestore document instead of creating duplicates.
     */
    suspend fun ensureDeviceId(): String {
        val stable = computeStableDeviceId(context)
        context.securityDataStore.edit { it[KEY_DEVICE_ID] = stable }
        syncBootPrefs.edit().putString(SYNC_KEY_DEVICE_ID, stable).apply()
        return stable
    }

    fun getDeviceIdSync(): String {
        val stored = syncBootPrefs.getString(SYNC_KEY_DEVICE_ID, null)
        if (!stored.isNullOrBlank()) return stored
        return computeStableDeviceId(context)
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.securityDataStore.edit { it[KEY_ONBOARDING_COMPLETED] = completed }
    }

    suspend fun saveDeviceSetup(
        deviceId: String,
        deviceName: String,
        ownerPhone: String,
        trustedNumbers: List<String>,
        lockScreenMessage: String,
        allowTrustedWithoutPin: Boolean
    ) {
        val cleanedNumbers = trustedNumbers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        context.securityDataStore.edit { prefs ->
            prefs[KEY_DEVICE_ID] = deviceId
            prefs[KEY_DEVICE_NAME] = deviceName.trim().ifEmpty { defaultDeviceName() }
            prefs[KEY_DEVICE_REGISTERED] = true
            prefs[KEY_SETUP_COMPLETE] = true
            prefs[KEY_OWNER_PHONE] = ownerPhone.trim()
            prefs[KEY_TRUSTED_NUMBERS] = encodeTrustedNumbers(cleanedNumbers)
            prefs[KEY_LOCK_MESSAGE] = lockScreenMessage.trim()
            prefs[KEY_ALLOW_TRUSTED_WITHOUT_PIN] = allowTrustedWithoutPin
        }
        syncBootPrefs.edit()
            .putBoolean(SYNC_KEY_REGISTERED, true)
            .putBoolean(SYNC_KEY_SETUP_COMPLETE, true)
            .putString(SYNC_KEY_DEVICE_ID, deviceId)
            .apply()
    }

    suspend fun updateTrustedNumbers(numbers: List<String>, ownerPhone: String? = null) {
        val cleaned = numbers.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        context.securityDataStore.edit { prefs ->
            prefs[KEY_TRUSTED_NUMBERS] = encodeTrustedNumbers(cleaned)
            if (ownerPhone != null) {
                prefs[KEY_OWNER_PHONE] = ownerPhone.trim()
            }
        }
    }

    suspend fun updateLockScreenMessage(message: String) {
        context.securityDataStore.edit { it[KEY_LOCK_MESSAGE] = message.trim() }
    }

    suspend fun updateFeatureToggles(
        flashlightEnabled: Boolean? = null,
        alarmEnabled: Boolean? = null,
        smsFallbackEnabled: Boolean? = null,
        allowTrustedWithoutPin: Boolean? = null,
        trackingIntervalSeconds: Int? = null
    ) {
        context.securityDataStore.edit { prefs ->
            flashlightEnabled?.let { prefs[KEY_FLASHLIGHT_ENABLED] = it }
            alarmEnabled?.let { prefs[KEY_ALARM_ENABLED] = it }
            smsFallbackEnabled?.let { prefs[KEY_SMS_FALLBACK_ENABLED] = it }
            allowTrustedWithoutPin?.let { prefs[KEY_ALLOW_TRUSTED_WITHOUT_PIN] = it }
            trackingIntervalSeconds?.let { prefs[KEY_TRACKING_INTERVAL_SEC] = it.coerceIn(5, 120) }
        }
    }

    suspend fun setEmergencyActive(
        active: Boolean,
        triggerSource: String = "",
        executionOptions: EmergencyExecutionOptions = EmergencyExecutionOptions()
    ) {
        val encodedOptions = runCatching { json.encodeToString(executionOptions) }.getOrNull()
        syncBootPrefs.edit()
            .putBoolean(SYNC_KEY_EMERGENCY_ACTIVE, active)
            .putString(SYNC_KEY_EMERGENCY_SOURCE, triggerSource)
            .apply {
                if (active && encodedOptions != null) {
                    putString(SYNC_KEY_EMERGENCY_OPTIONS, encodedOptions)
                } else if (!active) {
                    remove(SYNC_KEY_EMERGENCY_OPTIONS)
                }
            }
            .apply()

        context.securityDataStore.edit { prefs ->
            prefs[KEY_EMERGENCY_ACTIVE] = active
            prefs[KEY_EMERGENCY_SOURCE] = if (active) triggerSource else ""
            if (active && encodedOptions != null) {
                prefs[KEY_EMERGENCY_OPTIONS] = encodedOptions
            } else if (!active) {
                prefs.remove(KEY_EMERGENCY_OPTIONS)
            }
        }
    }

    fun getEmergencyExecutionOptionsSync(): EmergencyExecutionOptions {
        val raw = syncBootPrefs.getString(SYNC_KEY_EMERGENCY_OPTIONS, null)
        if (raw.isNullOrBlank()) return EmergencyExecutionOptions()
        return runCatching { json.decodeFromString<EmergencyExecutionOptions>(raw) }
            .getOrDefault(EmergencyExecutionOptions())
    }

    suspend fun recordLastSync(lat: Double? = null, lng: Double? = null) {
        val now = System.currentTimeMillis()
        context.securityDataStore.edit { prefs ->
            prefs[KEY_LAST_SYNC_MS] = now
            if (lat != null && lng != null) {
                prefs[KEY_LAST_LAT] = lat
                prefs[KEY_LAST_LNG] = lng
            }
        }
    }

    fun isEmergencyActiveSync(): Boolean = syncBootPrefs.getBoolean(SYNC_KEY_EMERGENCY_ACTIVE, false)
    fun isDeviceRegisteredSync(): Boolean = syncBootPrefs.getBoolean(SYNC_KEY_REGISTERED, false)
    fun isSetupCompleteSync(): Boolean =
        syncBootPrefs.getBoolean(SYNC_KEY_SETUP_COMPLETE, false) || isDeviceRegisteredSync()

    suspend fun clearDeviceRegistration() {
        syncBootPrefs.edit()
            .remove(SYNC_KEY_REGISTERED)
            .remove(SYNC_KEY_SETUP_COMPLETE)
            .remove(SYNC_KEY_EMERGENCY_ACTIVE)
            .remove(SYNC_KEY_EMERGENCY_SOURCE)
            .remove(SYNC_KEY_EMERGENCY_OPTIONS)
            .apply()
        context.securityDataStore.edit { prefs ->
            prefs[KEY_DEVICE_REGISTERED] = false
            prefs[KEY_SETUP_COMPLETE] = false
            prefs[KEY_EMERGENCY_ACTIVE] = false
            prefs[KEY_EMERGENCY_SOURCE] = ""
            prefs.remove(KEY_EMERGENCY_OPTIONS)
        }
    }

    suspend fun clearAll() {
        syncBootPrefs.edit().clear().apply()
        context.securityDataStore.edit { it.clear() }
    }

    private fun encodeTrustedNumbers(list: List<String>): String = list.joinToString("\n")
    private fun decodeTrustedNumbers(raw: String): List<String> =
        raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    private fun defaultDeviceName(): String =
        "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    companion object {
        private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val KEY_SETUP_COMPLETE = booleanPreferencesKey("setup_complete")
        private val KEY_DEVICE_ID = stringPreferencesKey("device_id")
        private val KEY_DEVICE_NAME = stringPreferencesKey("device_name")
        private val KEY_DEVICE_REGISTERED = booleanPreferencesKey("device_registered")
        private val KEY_OWNER_PHONE = stringPreferencesKey("owner_phone")
        private val KEY_TRUSTED_NUMBERS = stringPreferencesKey("trusted_numbers")
        private val KEY_LOCK_MESSAGE = stringPreferencesKey("lock_screen_message")
        private val KEY_ALLOW_TRUSTED_WITHOUT_PIN = booleanPreferencesKey("allow_trusted_without_pin")
        private val KEY_FLASHLIGHT_ENABLED = booleanPreferencesKey("flashlight_enabled")
        private val KEY_ALARM_ENABLED = booleanPreferencesKey("alarm_enabled")
        private val KEY_SMS_FALLBACK_ENABLED = booleanPreferencesKey("sms_fallback_enabled")
        private val KEY_TRACKING_INTERVAL_SEC = intPreferencesKey("tracking_interval_seconds")
        private val KEY_EMERGENCY_ACTIVE = booleanPreferencesKey("emergency_active")
        private val KEY_EMERGENCY_SOURCE = stringPreferencesKey("emergency_source")
        private val KEY_EMERGENCY_OPTIONS = stringPreferencesKey("emergency_execution_options")
        private val KEY_LAST_SYNC_MS = longPreferencesKey("last_sync_ms")
        private val KEY_LAST_LAT = doublePreferencesKey("last_lat")
        private val KEY_LAST_LNG = doublePreferencesKey("last_lng")

        private const val SYNC_KEY_EMERGENCY_ACTIVE = "sync_emergency_active"
        private const val SYNC_KEY_EMERGENCY_SOURCE = "sync_emergency_source"
        private const val SYNC_KEY_EMERGENCY_OPTIONS = "sync_emergency_options"
        private const val SYNC_KEY_REGISTERED = "sync_device_registered"
        private const val SYNC_KEY_SETUP_COMPLETE = "sync_setup_complete"
        private const val SYNC_KEY_DEVICE_ID = "sync_device_id"
        private const val SYNC_KEY_FALLBACK_SEED = "sync_device_fallback_seed"

        @SuppressLint("HardwareIds")
        fun computeStableDeviceId(context: Context): String {
            val androidId = runCatching {
                Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrNull()?.takeIf { it.isNotBlank() && it != "9774d56d682e549c" }

            val seed = if (androidId != null) {
                "$androidId:${context.packageName}"
            } else {
                val bootPrefs = context.getSharedPreferences("security_boot_state", Context.MODE_PRIVATE)
                val savedSeed = bootPrefs.getString(SYNC_KEY_FALLBACK_SEED, null)
                    ?: UUID.randomUUID().toString().also {
                        bootPrefs.edit().putString(SYNC_KEY_FALLBACK_SEED, it).apply()
                    }
                "$savedSeed:${context.packageName}"
            }

            val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }.take(16)
            return "dev_$hex"
        }
    }
}
