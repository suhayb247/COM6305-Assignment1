package com.eastwest.hospicecare.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** SR-01 tests. Low iteration count keeps them fast; the algorithm is identical. */
class PasswordHasherTest {

    private val hasher = PasswordHasher(iterations = 1_000)
    private val password = "correct horse battery staple"

    @Test
    fun verify_acceptsTheRightPassword() {
        val stored = hasher.hash(password.toCharArray())
        assertTrue(hasher.verify(password.toCharArray(), stored.hash, stored.salt))
    }

    @Test
    fun verify_rejectsAWrongPassword() {
        val stored = hasher.hash(password.toCharArray())
        assertFalse(hasher.verify("correct horse battery stapl3".toCharArray(), stored.hash, stored.salt))
    }

    @Test
    fun samePassword_getsDifferentSaltAndHash() {
        val a = hasher.hash(password.toCharArray())
        val b = hasher.hash(password.toCharArray())
        assertNotEquals(a.salt, b.salt)
        assertNotEquals(a.hash, b.hash)
    }

    @Test
    fun output_is16ByteSaltAnd256BitHash() {
        val stored = hasher.hash(password.toCharArray())
        assertEquals(16, Base64.getDecoder().decode(stored.salt).size)
        assertEquals(32, Base64.getDecoder().decode(stored.hash).size) // 256 bits
    }

    @Test
    fun hashIsNotThePasswordInAnyForm() {
        val stored = hasher.hash(password.toCharArray())
        assertFalse(stored.hash.contains(password))
        assertFalse(stored.toString().contains(stored.hash)) // toString hides it (SR-10)
    }

    @Test
    fun passwordArrayIsWipedAfterHashAndVerify() {
        val input = password.toCharArray()
        val stored = hasher.hash(input)
        assertTrue(input.all { it == '\u0000' })

        val again = password.toCharArray()
        hasher.verify(again, stored.hash, stored.salt)
        assertTrue(again.all { it == '\u0000' })
    }

    @Test
    fun differentIterationCount_doesNotVerify() {
        // Shows the work factor is really applied: same password and salt, other count.
        val stored = hasher.hash(password.toCharArray())
        assertFalse(PasswordHasher(iterations = 1_001).verify(password.toCharArray(), stored.hash, stored.salt))
    }
}
