package com.eastwest.hospicecare.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** A stored password: the PBKDF2 output and the salt used to make it, both Base64 text. */
data class HashedPassword(val hash: String, val salt: String) {
    // Do not print the hash or salt if this object ever reaches a log (SR-10).
    override fun toString(): String = "HashedPassword(***)"
}

/**
 * Password hashing for SR-01, using only the JDK (javax.crypto), so no extra
 * dependency is needed.
 *
 * How it works:
 *  - A fresh 16-byte random salt per password. Two staff with the same password
 *    get different hashes, so precomputed (rainbow) tables are useless and
 *    cracking one hash does not reveal anyone else's.
 *  - PBKDF2WithHmacSHA256 runs HMAC-SHA256 [iterations] times. That makes every
 *    guess slow for an attacker who has copied the database, while one login
 *    stays fast enough for a real user.
 *  - 256-bit output, the natural size for SHA-256.
 *
 * Passwords arrive as a CharArray, not a String. A String cannot be changed, so
 * it stays in memory until the garbage collector runs. A CharArray can be
 * overwritten with zeros as soon as we are finished with it, which this class
 * always does, even if hashing throws.
 *
 * @param iterations PBKDF2 work factor. Production uses the default; unit tests
 *   pass a small number so the test suite stays fast.
 */
class PasswordHasher(private val iterations: Int = DEFAULT_ITERATIONS) {

    init {
        require(iterations > 0) { "iterations must be positive" }
    }

    private val random = SecureRandom() // cryptographically strong, unlike java.util.Random

    /** Hashes [password] with a new random salt, then wipes [password]. */
    fun hash(password: CharArray): HashedPassword {
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val derived = derive(password, salt)
        return HashedPassword(hash = b64(derived), salt = b64(salt))
    }

    /**
     * Re-derives the hash from [password] and the stored salt, compares it with
     * the stored hash, then wipes [password].
     */
    fun verify(password: CharArray, storedHash: String, storedSalt: String): Boolean {
        val salt = Base64.getDecoder().decode(storedSalt)
        val expected = Base64.getDecoder().decode(storedHash)
        val actual = derive(password, salt)
        // MessageDigest.isEqual takes the same time however many bytes match.
        // A plain == can stop at the first different byte, and an attacker timing
        // many attempts could use that to learn the hash one byte at a time.
        return MessageDigest.isEqual(expected, actual)
    }

    private fun derive(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            // PBEKeySpec keeps its own copy of the password, so clear both copies.
            spec.clearPassword()
            password.fill('\u0000')
        }
    }

    private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    companion object {
        const val ALGORITHM = "PBKDF2WithHmacSHA256"
        const val SALT_BYTES = 16
        const val KEY_BITS = 256

        /**
         * 210,000 is the default chosen for this project. OWASP's current figure for
         * PBKDF2-HMAC-SHA256 is 600,000 (210,000 is OWASP's figure for HMAC-SHA512).
         * The design doc says to tune for about 0.5 to 1 s per hash on the test phone,
         * so measure on the device and raise this if the time allows.
         */
        const val DEFAULT_ITERATIONS = 210_000
    }
}
