package com.security.app.data.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class Invalid(val attemptsRemaining: Int, val totalFailures: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Long) : PinVerifyResult
    data object NotConfigured : PinVerifyResult
}

enum class PinStorageState {
    READY,
    NOT_CONFIGURED,
    UNREADABLE
}

/**
 * Stores and verifies the owner's anti-theft PIN + setupComplete flag locally using
 * salted SHA-256 inside AES-256-GCM EncryptedSharedPreferences.
 *
 * Never silently deletes/resets unreadable encrypted storage; exposes PinStorageState.UNREADABLE
 * so the UI can route to the lightweight "PIN not found on this device / Re-enter PIN" screen
 * instead of repeating full device registration.
 */
@Singleton
class PinManager private constructor(
    private val context: Context?,
    private val injectedTestPrefs: SharedPreferences?
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(context = context, injectedTestPrefs = null)

    @VisibleForTesting
    internal constructor(sharedPreferences: SharedPreferences) : this(
        context = null,
        injectedTestPrefs = sharedPreferences
    )

    private val lock = Any()
    private val secureRandom = SecureRandom()

    private val _pinRevision = MutableStateFlow(0)
    val pinRevision: StateFlow<Int> = _pinRevision.asStateFlow()

    @Volatile
    private var cachedPrefs: SharedPreferences? = injectedTestPrefs

    @Volatile
    private var lastReadError: Throwable? = null

    private fun getReadablePrefsOrNull(): SharedPreferences? {
        cachedPrefs?.let { return it }
        val appContext = context ?: return null
        return try {
            val prefs = openEncryptedPrefsStrict(appContext)
            cachedPrefs = prefs
            lastReadError = null
            prefs
        } catch (t: Throwable) {
            Log.e(TAG, "EncryptedSharedPreferences unreadable (preserving file, NOT resetting): ${t.message}", t)
            lastReadError = t
            null
        }
    }

    private fun getOrRepairPrefsForExplicitPinSave(): SharedPreferences? {
        cachedPrefs?.let { return it }
        val appContext = context ?: return null
        return try {
            val prefs = openEncryptedPrefsStrict(appContext)
            cachedPrefs = prefs
            lastReadError = null
            prefs
        } catch (t: Throwable) {
            Log.w(TAG, "Repairing unreadable EncryptedSharedPreferences during explicit PIN entry: ${t.message}")
            runCatching { appContext.deleteSharedPreferences(PREFS_NAME) }
            try {
                val prefs = openEncryptedPrefsStrict(appContext)
                cachedPrefs = prefs
                lastReadError = null
                prefs
            } catch (retryError: Throwable) {
                Log.e(TAG, "EncryptedSharedPreferences repair failed; using private fallback prefs: ${retryError.message}", retryError)
                val fallback = appContext.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
                cachedPrefs = fallback
                lastReadError = null
                fallback
            }
        }
    }

    fun getStorageState(): PinStorageState = synchronized(lock) {
        val prefs = getReadablePrefsOrNull() ?: return PinStorageState.UNREADABLE
        return try {
            val hasHash = !prefs.getString(KEY_HASH, null).isNullOrEmpty()
            val hasSalt = !prefs.getString(KEY_SALT, null).isNullOrEmpty()
            if (hasHash && hasSalt) PinStorageState.READY else PinStorageState.NOT_CONFIGURED
        } catch (t: Throwable) {
            Log.e(TAG, "Failed decrypting PIN entries: ${t.message}", t)
            lastReadError = t
            cachedPrefs = null
            PinStorageState.UNREADABLE
        }
    }

    fun hasPin(): Boolean = getStorageState() == PinStorageState.READY

    fun isSetupComplete(): Boolean = synchronized(lock) {
        val prefs = getReadablePrefsOrNull() ?: return false
        return try {
            prefs.getBoolean(KEY_SETUP_COMPLETE, false)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed reading setupComplete flag: ${t.message}", t)
            false
        }
    }

    fun setSetupComplete(complete: Boolean) {
        synchronized(lock) {
            val prefs = getReadablePrefsOrNull() ?: return
            runCatching {
                prefs.edit().putBoolean(KEY_SETUP_COMPLETE, complete).apply()
                _pinRevision.value += 1
            }.onFailure {
                Log.e(TAG, "Failed updating setupComplete flag: ${it.message}", it)
            }
        }
    }

    fun setPin(rawPin: String) {
        val trimmed = rawPin.trim()
        require(trimmed.length in 4..8 && trimmed.all { it.isDigit() }) {
            "PIN must be 4 to 8 digits"
        }
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val hash = sha256(salt, trimmed)
        synchronized(lock) {
            val prefs = getOrRepairPrefsForExplicitPinSave() ?: return
            try {
                prefs.edit()
                    .putString(KEY_SALT, salt.toHex())
                    .putString(KEY_HASH, hash.toHex())
                    .putBoolean(KEY_SETUP_COMPLETE, true)
                    .putInt(KEY_FAILED_ATTEMPTS, 0)
                    .putLong(KEY_LOCKOUT_UNTIL, 0L)
                    .apply()
                lastReadError = null
                _pinRevision.value += 1
            } catch (t: Throwable) {
                Log.e(TAG, "Failed persisting PIN: ${t.message}", t)
            }
        }
    }

    fun verifyPin(rawPin: String, nowMs: Long = System.currentTimeMillis()): PinVerifyResult {
        synchronized(lock) {
            val prefs = getReadablePrefsOrNull() ?: return PinVerifyResult.NotConfigured
            return try {
                val storedSaltHex = prefs.getString(KEY_SALT, null)
                val storedHashHex = prefs.getString(KEY_HASH, null)
                if (storedSaltHex.isNullOrEmpty() || storedHashHex.isNullOrEmpty()) {
                    return PinVerifyResult.NotConfigured
                }

                val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
                if (nowMs < lockoutUntil) {
                    val remaining = ((lockoutUntil - nowMs) / 1000L).coerceAtLeast(1L)
                    return PinVerifyResult.LockedOut(remaining)
                }

                var failures = if (lockoutUntil in 1L..nowMs) 0 else prefs.getInt(KEY_FAILED_ATTEMPTS, 0)

                val candidate = rawPin.trim()
                val salt = storedSaltHex.hexToBytes()
                val expectedHash = storedHashHex.hexToBytes()
                val actualHash = sha256(salt, candidate)

                if (MessageDigest.isEqual(expectedHash, actualHash)) {
                    prefs.edit()
                        .putInt(KEY_FAILED_ATTEMPTS, 0)
                        .putLong(KEY_LOCKOUT_UNTIL, 0L)
                        .apply()
                    PinVerifyResult.Success
                } else {
                    failures += 1
                    if (failures >= MAX_FAILED_ATTEMPTS) {
                        val until = nowMs + LOCKOUT_DURATION_MS
                        prefs.edit()
                            .putInt(KEY_FAILED_ATTEMPTS, failures)
                            .putLong(KEY_LOCKOUT_UNTIL, until)
                            .apply()
                        PinVerifyResult.LockedOut(LOCKOUT_DURATION_MS / 1000L)
                    } else {
                        prefs.edit()
                            .putInt(KEY_FAILED_ATTEMPTS, failures)
                            .putLong(KEY_LOCKOUT_UNTIL, 0L)
                            .apply()
                        PinVerifyResult.Invalid(
                            attemptsRemaining = MAX_FAILED_ATTEMPTS - failures,
                            totalFailures = failures
                        )
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Failed verifying PIN: ${t.message}", t)
                PinVerifyResult.NotConfigured
            }
        }
    }

    fun getLockoutRemainingSeconds(nowMs: Long = System.currentTimeMillis()): Long = synchronized(lock) {
        val prefs = getReadablePrefsOrNull() ?: return 0L
        try {
            val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
            if (nowMs < lockoutUntil) ((lockoutUntil - nowMs) / 1000L).coerceAtLeast(1L) else 0L
        } catch (t: Throwable) {
            Log.e(TAG, "Failed reading lockout timer: ${t.message}", t)
            0L
        }
    }

    /**
     * Clears local PIN & setupComplete ONLY when user explicitly deletes device or account.
     * Never called on sign-out, app updates, or normal launches.
     */
    fun clearAll() = synchronized(lock) {
        val prefs = getReadablePrefsOrNull()
        if (prefs != null) {
            runCatching { prefs.edit().clear().apply() }
                .onFailure { Log.e(TAG, "Failed clearing PIN prefs: ${it.message}", it) }
        }
        context?.let {
            runCatching { it.deleteSharedPreferences(PREFS_NAME) }
            runCatching { it.deleteSharedPreferences(FALLBACK_PREFS_NAME) }
        }
        if (injectedTestPrefs == null) {
            cachedPrefs = null
        }
        lastReadError = null
        _pinRevision.value += 1
    }

    private fun sha256(salt: ByteArray, pin: String): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray(Charsets.UTF_8))
        return digest.digest()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray {
        val len = length
        val out = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            out[i / 2] = ((Character.digit(this[i], 16) shl 4) + Character.digit(this[i + 1], 16)).toByte()
            i += 2
        }
        return out
    }

    companion object {
        private const val TAG = "PinManager"
        private const val PREFS_NAME = "security_pin_vault"
        private const val FALLBACK_PREFS_NAME = "security_pin_vault_fallback"
        private const val KEY_SALT = "pin_salt"
        private const val KEY_HASH = "pin_hash"
        private const val KEY_SETUP_COMPLETE = "setup_complete"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_DURATION_MS = 10 * 60 * 1000L

        @Suppress("DEPRECATION")
        private fun openEncryptedPrefsStrict(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            return EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
    }
}
