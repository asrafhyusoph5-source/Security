package com.security.app.data.security

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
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

/**
 * Stores and verifies the owner's anti-theft PIN locally using salted SHA-256
 * inside AES-256-GCM EncryptedSharedPreferences (with safe Keystore fallback
 * so OEM Keystore quirks never crash the app on first launch).
 */
@Singleton
class PinManager private constructor(
    private val prefsProvider: () -> SharedPreferences
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({
        createEncryptedPrefsSafely(context)
    })

    @VisibleForTesting
    internal constructor(sharedPreferences: SharedPreferences) : this({ sharedPreferences })

    private val prefs: SharedPreferences by lazy { prefsProvider() }

    private val lock = Any()
    private val secureRandom = SecureRandom()

    fun hasPin(): Boolean = synchronized(lock) {
        try {
            !prefs.getString(KEY_HASH, null).isNullOrEmpty() &&
                !prefs.getString(KEY_SALT, null).isNullOrEmpty()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed reading PIN state: ${t.message}", t)
            false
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
            try {
                prefs.edit()
                    .putString(KEY_SALT, salt.toHex())
                    .putString(KEY_HASH, hash.toHex())
                    .putInt(KEY_FAILED_ATTEMPTS, 0)
                    .putLong(KEY_LOCKOUT_UNTIL, 0L)
                    .apply()
            } catch (t: Throwable) {
                Log.e(TAG, "Failed persisting PIN: ${t.message}", t)
            }
        }
    }

    fun verifyPin(rawPin: String, nowMs: Long = System.currentTimeMillis()): PinVerifyResult {
        synchronized(lock) {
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
        try {
            val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
            if (nowMs < lockoutUntil) ((lockoutUntil - nowMs) / 1000L).coerceAtLeast(1L) else 0L
        } catch (t: Throwable) {
            Log.e(TAG, "Failed reading lockout timer: ${t.message}", t)
            0L
        }
    }

    fun clearAll() = synchronized(lock) {
        runCatching { prefs.edit().clear().apply() }
            .onFailure { Log.e(TAG, "Failed clearing PIN prefs: ${it.message}", it) }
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
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_DURATION_MS = 10 * 60 * 1000L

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
                Log.e(TAG, "EncryptedSharedPreferences failed; resetting & trying fallback: ${t.message}", t)
                // Attempt deleting corrupted Tink keyset preference once and retrying
                runCatching {
                    context.deleteSharedPreferences(PREFS_NAME)
                }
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
                } catch (retryError: Throwable) {
                    Log.e(TAG, "EncryptedSharedPreferences retry failed; using private fallback prefs: ${retryError.message}", retryError)
                    context.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
                }
            }
        }
    }
}
