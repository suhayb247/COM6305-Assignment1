package com.eastwest.hospicecare.security

/**
 * The 32-byte database passphrase in plaintext (US-17, SR-06). It lives in memory
 * only for the moment it takes to open the database, then [wipe] overwrites it with
 * zeros.
 *
 * It is a ByteArray, not a String, on purpose: a String cannot be changed once
 * created, so it would stay in memory until the garbage collector reused that space.
 * An array can be zeroed straight away.
 *
 * It is not a data class, so no generated toString(), equals() or hashCode() can
 * expose the bytes. [toString] is redacted, so a stray log line or a crash report
 * cannot print the key (SR-10).
 */
class Passphrase(
    // Callers that need the raw bytes (only the SQLCipher open helper factory) get this
    // same array, so wiping it here wipes what they hold too.
    private val bytes: ByteArray,
) : AutoCloseable {

    @Volatile
    var isWiped: Boolean = false
        private set

    /**
     * The raw bytes, not a copy: a copy would be a second plaintext key in memory
     * that [wipe] could not reach. Refuses to hand out a wiped (all-zero) key.
     */
    fun bytes(): ByteArray {
        check(!isWiped) { "Passphrase already wiped" }
        return bytes
    }

    /** Overwrites every byte with 0. Safe to call more than once. */
    fun wipe() {
        bytes.fill(0)
        isWiped = true
    }

    /** `passphrase.use { ... }` wipes it when the block ends, even if the block throws. */
    override fun close() = wipe()

    override fun toString(): String = "Passphrase(<redacted>)"
}
