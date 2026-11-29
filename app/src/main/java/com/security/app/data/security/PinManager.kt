package com.security.app.data.security

import android.content.Context
import android.content.SharedPreferences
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
 * inside AES-256-GCM EncryptedSharedPreferences.
 *
 * Security invariants:
 * - Never exposes the plaintext PIN or stored hash.
 * - Enforces constant-time byte comparison via MessageDigest.isEqual.
 * - Locks out for 10 minutes after 5 consecutive failed attempts.
 */
@Singleton
class PinManager private constructor(
    private val prefsProvider: () -> SharedPreferences
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this({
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
    })

    @VisibleForTesting
    internal constructor(sharedPreferences: SharedPreferences) : this({ sharedPreferences })

    private val prefs: SharedPreferences by lazy { prefsProvider() }

    private val lock = Any()
    private val secureRandom = SecureRandom()

    fun hasPin(): Boolean = synchronized(lock) {
        !prefs.getString(KEY_HASH, null).isNullOrEmpty() &&
            !prefs.getString(KEY_SALT, null).isNullOrEmpty()
    }

    fun setPin(rawPin: String) {
        val trimmed = rawPin.trim()
        require(trimmed.length in 4..8 && trimmed.all { it.isDigit() }) {
            "PIN must be 4 to 8 digits"
        }
        val salt = ByteArray(16).also { secureRandom.nextBytes(it) }
        val hash = sha256(salt, trimmed)
        synchronized(lock) {
            prefs.edit()
                .putString(KEY_SALT, salt.toHex())
                .putString(KEY_HASH, hash.toHex())
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, 0L)
                .apply()
        }
    }

    fun verifyPin(rawPin: String, nowMs: Long = System.currentTimeMillis()): PinVerifyResult {
        synchronized(lock) {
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

            // Reset stale lockout counter if previous lockout expired
            var failures = if (lockoutUntil in 1L..nowMs) 0 else prefs.getInt(KEY_FAILED_ATTEMPTS, 0)

            val candidate = rawPin.trim()
            val salt = storedSaltHex.hexToBytes()
            val expectedHash = storedHashHex.hexToBytes()
            val actualHash = sha256(salt, candidate)

            return if (MessageDigest.isEqual(expectedHash, actualHash)) {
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
        }
    }

    fun getLockoutRemainingSeconds(nowMs: Long = System.currentTimeMillis()): Long = synchronized(lock) {
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
        if (nowMs < lockoutUntil) ((lockoutUntil - nowMs) / 1000L).coerceAtLeast(1L) else 0L
    }

    fun clearAll() = synchronized(lock) {
        prefs.edit().clear().apply()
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
        private const val PREFS_NAME = "security_pin_vault"
        private const val KEY_SALT = "pin_salt"
        private const val KEY_HASH = "pin_hash"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until"
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_DURATION_MS = 10 * 60 * 1000L
    }
}
