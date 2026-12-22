package com.ubos.hr.domain

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PBKDF2-HMAC-SHA256 credential hashing with a unique random salt per credential.
 *
 * Stored format: pbkdf2_sha256$<iterations>$<saltHex>$<hashHex>
 *
 * The application never stores or logs a plaintext password. Verification is constant-time.
 */
object PasswordHasher {
    const val ALGORITHM = "PBKDF2WithHmacSHA256"
    const val DEFAULT_ITERATIONS = 120_000
    const val MIN_PASSWORD_LENGTH = 8
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val PREFIX = "pbkdf2_sha256"

    fun hash(password: CharArray, iterations: Int = DEFAULT_ITERATIONS,
             random: SecureRandom = SecureRandom()): String {
        require(password.size >= MIN_PASSWORD_LENGTH) {
            "Password must be at least $MIN_PASSWORD_LENGTH characters"
        }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val derived = derive(password, salt, iterations)
        return "$PREFIX\$$iterations\$${toHex(salt)}\$${toHex(derived)}"
    }

    /** Returns true only for a well-formed stored value and the matching password. */
    fun verify(password: CharArray, stored: String?): Boolean {
        val parts = stored?.split('$') ?: return false
        if (parts.size != 4 || parts[0] != PREFIX) return false
        val iterations = parts[1].toIntOrNull() ?: return false
        if (iterations < 10_000) return false
        val salt = fromHex(parts[2]) ?: return false
        val expected = fromHex(parts[3]) ?: return false
        if (salt.isEmpty() || expected.isEmpty()) return false
        return MessageDigest.isEqual(expected, derive(password, salt, iterations))
    }

    fun isWellFormed(stored: String?): Boolean {
        val parts = stored?.split('$') ?: return false
        return parts.size == 4 && parts[0] == PREFIX &&
            (parts[1].toIntOrNull() ?: 0) >= 10_000 &&
            fromHex(parts[2])?.isNotEmpty() == true && fromHex(parts[3])?.isNotEmpty() == true
    }

    /** Policy check shared by the setup UI and tests. Returns an error message or null. */
    fun policyError(password: CharArray, confirm: CharArray? = null): String? = when {
        password.size < MIN_PASSWORD_LENGTH -> "Password must be at least $MIN_PASSWORD_LENGTH characters"
        !password.any { it.isDigit() } -> "Password must contain at least one digit"
        !password.any { it.isLetter() } -> "Password must contain at least one letter"
        confirm != null && !password.contentEquals(confirm) -> "Passwords do not match"
        else -> null
    }

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    private fun fromHex(hex: String): ByteArray? {
        if (hex.isEmpty() || hex.length % 2 != 0) return null
        return runCatching {
            ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }.getOrNull()
    }
}
