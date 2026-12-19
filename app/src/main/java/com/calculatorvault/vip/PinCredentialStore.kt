package com.calculatorvault.vip

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Stores a salted, slow password hash. The PIN itself is never persisted.
 * This is an access gate, not a substitute for the Keystore-backed file
 * encryption is provided separately by VaultEncryption.
 */
internal class PinCredentialStore(context: Context) {
    private val preferences = context.getSharedPreferences("vault_pin_credentials", Context.MODE_PRIVATE)

    fun isConfigured(): Boolean = preferences.contains(KEY_HASH) && preferences.contains(KEY_SALT)

    @Synchronized
    fun savePin(pin: String): Boolean {
        if (!isValidPin(pin)) return false
        return try {
            val salt = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes)
            val hash = PinHasher.derive(pin, salt)
            preferences.edit()
                .putString(KEY_SALT, salt.toHex())
                .putString(KEY_HASH, hash.toHex())
                .remove(KEY_FAILURES)
                .remove(KEY_LOCK_UNTIL)
                .commit()
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun verifyPin(pin: String): PinCheckResult {
        val now = System.currentTimeMillis()
        val lockUntil = preferences.getLong(KEY_LOCK_UNTIL, 0L)
        if (now < lockUntil) return PinCheckResult.Locked(lockUntil - now)

        val salt = preferences.getString(KEY_SALT, null)?.hexToBytes()
            ?: return PinCheckResult.NotConfigured
        val expected = preferences.getString(KEY_HASH, null)?.hexToBytes()
            ?: return PinCheckResult.NotConfigured

        val matches = try {
            PinHasher.matches(pin, salt, expected)
        } catch (_: Exception) {
            false
        }
        if (matches) {
            preferences.edit().remove(KEY_FAILURES).remove(KEY_LOCK_UNTIL).apply()
            return PinCheckResult.Success
        }

        val failures = preferences.getInt(KEY_FAILURES, 0) + 1
        if (failures >= MAX_FAILURES) {
            preferences.edit()
                .putInt(KEY_FAILURES, 0)
                .putLong(KEY_LOCK_UNTIL, now + LOCK_DURATION_MS)
                .apply()
            return PinCheckResult.Locked(LOCK_DURATION_MS)
        }
        preferences.edit().putInt(KEY_FAILURES, failures).apply()
        return PinCheckResult.Invalid
    }

    private fun isValidPin(pin: String) = pin.length in 4..6 && pin.all(Char::isDigit)

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray? {
        if (length % 2 != 0 || any { it.digitToIntOrNull(16) == null }) return null
        return chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    private companion object {
        const val KEY_SALT = "pin_salt"
        const val KEY_HASH = "pin_hash"
        const val KEY_FAILURES = "failed_attempts"
        const val KEY_LOCK_UNTIL = "lock_until"
        const val SALT_BYTES = 16
        const val MAX_FAILURES = 5
        const val LOCK_DURATION_MS = 30_000L
    }
}

internal sealed class PinCheckResult {
    data object Success : PinCheckResult()
    data object Invalid : PinCheckResult()
    data object NotConfigured : PinCheckResult()
    data class Locked(val remainingMillis: Long) : PinCheckResult()
}

/** Deterministic, independently testable PIN hashing primitive. */
internal object PinHasher {
    private const val KEY_BITS = 256
    private const val PBKDF2_ITERATIONS = 150_000

    fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun matches(pin: String, salt: ByteArray, expected: ByteArray): Boolean =
        MessageDigest.isEqual(expected, derive(pin, salt))
}
