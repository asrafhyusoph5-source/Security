package com.security.app.data.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.security.app.data.model.BuiltInCommandRole
import com.security.app.data.model.CommandConfig
import com.security.app.data.model.CommandProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists user-editable SMS command profiles and slider tuning (GPS interval, siren volume,
 * strobe speed) locally inside EncryptedSharedPreferences with safe Keystore fallback.
 * Never stores the PIN.
 */
@Singleton
class CommandConfigStore private constructor(
    private val prefsProvider: () -> SharedPreferences
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({
        createEncryptedPrefsSafely(context)
    })

    @VisibleForTesting
    internal constructor(sharedPreferences: SharedPreferences) : this({ sharedPreferences })

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences by lazy { prefsProvider() }

    private val _configFlow = MutableStateFlow(loadConfigInternal())
    val configFlow: StateFlow<CommandConfig> = _configFlow.asStateFlow()

    fun getConfig(): CommandConfig = _configFlow.value

    fun updateConfig(transform: (CommandConfig) -> CommandConfig): CommandConfig {
        synchronized(lock) {
            val updated = sanitizeConfig(transform(_configFlow.value))
            persistConfigInternal(updated)
            _configFlow.value = updated
            return updated
        }
    }

    fun upsertProfile(profile: CommandProfile): Result<CommandConfig> {
        val normalizedKeyword = normalizeKeyword(profile.keyword)
        val validationError = validateKeyword(normalizedKeyword, profile.id)
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }

        val cleaned = profile.copy(keyword = normalizedKeyword)
        val updated = updateConfig { current ->
            val exists = current.profiles.any { it.id == cleaned.id }
            val nextProfiles = if (exists) {
                current.profiles.map { if (it.id == cleaned.id) cleaned else it }
            } else {
                current.profiles + cleaned
            }
            current.copy(profiles = nextProfiles)
        }
        return Result.success(updated)
    }

    fun deleteProfile(profileId: String): Result<CommandConfig> {
        val current = _configFlow.value
        val target = current.profiles.firstOrNull { it.id == profileId }
            ?: return Result.failure(IllegalArgumentException("Command not found."))
        if (target.role != BuiltInCommandRole.CUSTOM) {
            return Result.failure(IllegalArgumentException("Core built-in commands can be disabled or renamed, but not deleted."))
        }
        val updated = updateConfig { cfg ->
            cfg.copy(profiles = cfg.profiles.filterNot { it.id == profileId })
        }
        return Result.success(updated)
    }

    fun validateKeyword(rawKeyword: String, editingProfileId: String? = null): String? {
        val normalized = normalizeKeyword(rawKeyword)
        if (normalized.length < 2 || normalized.length > 24) {
            return "Keyword must be 2–24 characters."
        }
        if (!KEYWORD_REGEX.matches(normalized)) {
            return "Use letters, numbers, '-' or '_' only (no spaces)."
        }
        val duplicate = _configFlow.value.profiles.any {
            it.id != editingProfileId && it.keyword.equals(normalized, ignoreCase = true)
        }
        if (duplicate) {
            return "Keyword '$normalized' is already used by another command."
        }
        return null
    }

    fun resetToDefaults(): CommandConfig {
        synchronized(lock) {
            val defaults = CommandConfig()
            persistConfigInternal(defaults)
            _configFlow.value = defaults
            return defaults
        }
    }

    fun clearAll() {
        synchronized(lock) {
            runCatching { prefs.edit().clear().apply() }
            _configFlow.value = CommandConfig()
        }
    }

    private fun loadConfigInternal(): CommandConfig {
        val raw = runCatching { prefs.getString(KEY_COMMAND_CONFIG_JSON, null) }.getOrNull()
        if (raw.isNullOrBlank()) return CommandConfig()
        return runCatching {
            sanitizeConfig(json.decodeFromString<CommandConfig>(raw))
        }.getOrElse { err ->
            Log.w(TAG, "Failed decoding CommandConfig; using defaults: ${err.message}")
            CommandConfig()
        }
    }

    private fun persistConfigInternal(config: CommandConfig) {
        runCatching {
            val encoded = json.encodeToString(config)
            prefs.edit().putString(KEY_COMMAND_CONFIG_JSON, encoded).apply()
        }.onFailure { err ->
            Log.e(TAG, "Failed persisting CommandConfig: ${err.message}", err)
        }
    }

    private fun sanitizeConfig(config: CommandConfig): CommandConfig {
        val profiles = config.profiles.ifEmpty { CommandConfig.defaultCommandProfiles() }
        return config.copy(
            profiles = profiles,
            gpsIntervalSeconds = config.gpsIntervalSeconds.coerceIn(5, 120),
            sirenVolumePercent = config.sirenVolumePercent.coerceIn(10, 100),
            strobeSpeedLevel = config.strobeSpeedLevel.coerceIn(1, 3)
        )
    }

    companion object {
        private const val TAG = "CommandConfigStore"
        private const val PREFS_NAME = "security_command_vault"
        private const val FALLBACK_PREFS_NAME = "security_command_vault_fallback"
        private const val KEY_COMMAND_CONFIG_JSON = "command_config_json"
        private val KEYWORD_REGEX = Regex("^[A-Z0-9_-]{2,24}$")

        fun normalizeKeyword(raw: String): String = raw.trim().uppercase()

        @Suppress("DEPRECATION")
        private fun createEncryptedPrefsSafely(context: Context): SharedPreferences {
            return try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()

                EncryptedSharedPreferences.create(
                    context,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (t: Throwable) {
                Log.e(TAG, "EncryptedSharedPreferences failed for commands; resetting & retrying: ${t.message}", t)
                runCatching { context.deleteSharedPreferences(PREFS_NAME) }
                try {
                    val masterKey = MasterKey.Builder(context)
                        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                        .build()
                    EncryptedSharedPreferences.create(
                        context,
                        PREFS_NAME,
                        masterKey,
                        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                    )
                } catch (retryErr: Throwable) {
                    Log.e(TAG, "EncryptedSharedPreferences retry failed; using private fallback: ${retryErr.message}", retryErr)
                    context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
                }
            }
        }
    }
}
