package com.eastwest.hospicecare.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * US-17 / SR-06: the passphrase wrap/unwrap round trip, and that damage to the
 * saved file or a lost key fails safely instead of returning a wrong key.
 *
 * Android Keystore does not exist on the JVM, so [SoftwareKeyProvider] makes an
 * ordinary AES-256 key with javax.crypto. Everything else (the GCM encryption, the
 * file format, the error handling) is KeyManager's real code.
 */
class KeyManagerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** Stands in for Android Keystore: same interface, key held in memory. */
    private class SoftwareKeyProvider : WrappingKeyProvider {
        private var current: SecretKey? = null
        override fun getKey(): SecretKey? = current
        override fun createKey(): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { current = it }
        override fun deleteKey() { current = null }
    }

    private val provider = SoftwareKeyProvider()
    private val file: File get() = File(tmp.root, KeyManager.WRAPPED_FILE_NAME)
    private fun manager() = KeyManager(provider, file)

    // Layout: [version][ivLength][iv...][ciphertext + tag...]
    private fun ivOffset() = 2
    private fun ciphertextOffset(bytes: ByteArray) = 2 + bytes[1]

    @Test
    fun firstRun_creates32BytePassphraseAndSavesOnlyCiphertext() {
        val first = manager().loadOrCreate(canStartFresh = true)
        val plain = first.bytes().copyOf()

        assertEquals(32, plain.size)
        assertTrue(file.exists())
        // The saved file must not contain the plaintext passphrase anywhere.
        val saved = file.readBytes()
        assertFalse(saved.toList().windowed(plain.size).any { it == plain.toList() })
    }

    @Test
    fun roundTrip_secondStartUnwrapsTheSamePassphrase() {
        val created = manager().loadOrCreate(canStartFresh = true).bytes().copyOf()

        // A new KeyManager, as after an app restart: same file, same Keystore key.
        val reloaded = manager().loadOrCreate(canStartFresh = false).bytes()

        assertArrayEquals(created, reloaded)
    }

    @Test
    fun eachInstall_getsADifferentPassphraseAndIv() {
        val a = manager().loadOrCreate(canStartFresh = true).bytes().copyOf()
        val ivA = file.readBytes().copyOfRange(ivOffset(), ivOffset() + 12)
        file.delete()
        val b = manager().loadOrCreate(canStartFresh = true).bytes().copyOf()
        val ivB = file.readBytes().copyOfRange(ivOffset(), ivOffset() + 12)

        assertNotEquals(a.toList(), b.toList())
        assertNotEquals(ivA.toList(), ivB.toList()) // randomised IV, never reused
    }

    @Test
    fun tamperedCiphertext_failsInsteadOfReturningAWrongKey() {
        manager().loadOrCreate(canStartFresh = true)
        val bytes = file.readBytes()
        val i = ciphertextOffset(bytes)
        bytes[i] = (bytes[i].toInt() xor 0x01).toByte()
        file.writeBytes(bytes)

        val e = assertThrows(DatabaseKeyException::class.java) { manager().loadOrCreate(canStartFresh = false) }
        assertEquals(DatabaseKeyException.Reason.KEY_INVALID, e.reason)
    }

    @Test
    fun tamperedIv_fails() {
        manager().loadOrCreate(canStartFresh = true)
        val bytes = file.readBytes()
        bytes[ivOffset()] = (bytes[ivOffset()].toInt() xor 0x01).toByte()
        file.writeBytes(bytes)

        val e = assertThrows(DatabaseKeyException::class.java) { manager().loadOrCreate(canStartFresh = false) }
        assertEquals(DatabaseKeyException.Reason.KEY_INVALID, e.reason)
    }

    @Test
    fun wrongKey_fails() {
        manager().loadOrCreate(canStartFresh = true)
        provider.createKey() // a different key under the same name, as after a Keystore reset

        val e = assertThrows(DatabaseKeyException::class.java) { manager().loadOrCreate(canStartFresh = false) }
        assertEquals(DatabaseKeyException.Reason.KEY_INVALID, e.reason)
    }

    @Test
    fun truncatedFile_fails() {
        manager().loadOrCreate(canStartFresh = true)
        file.writeBytes(file.readBytes().copyOf(10))

        val e = assertThrows(DatabaseKeyException::class.java) { manager().loadOrCreate(canStartFresh = false) }
        assertEquals(DatabaseKeyException.Reason.WRAPPED_KEY_CORRUPT, e.reason)
    }

    @Test
    fun keystoreKeyMissing_withEncryptedDatabase_failsAndKeepsTheFile() {
        manager().loadOrCreate(canStartFresh = true)
        val before = file.readBytes()
        provider.deleteKey()

        val e = assertThrows(DatabaseKeyException::class.java) { manager().loadOrCreate(canStartFresh = false) }
        assertEquals(DatabaseKeyException.Reason.KEYSTORE_KEY_MISSING, e.reason)
        // Nothing destroyed: the file is untouched, so the data is not made any harder to recover.
        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun wrappedFileMissing_withEncryptedDatabase_fails() {
        val e = assertThrows(DatabaseKeyException::class.java) { manager().loadOrCreate(canStartFresh = false) }
        assertEquals(DatabaseKeyException.Reason.WRAPPED_KEY_MISSING, e.reason)
        assertFalse(file.exists())
    }

    @Test
    fun keystoreKeyMissing_withNoDatabase_makesANewKey() {
        val old = manager().loadOrCreate(canStartFresh = true).bytes().copyOf()
        provider.deleteKey()

        val fresh = manager().loadOrCreate(canStartFresh = true).bytes().copyOf()

        assertNotEquals(old.toList(), fresh.toList())
        // And the new one round-trips.
        assertArrayEquals(fresh, manager().loadOrCreate(canStartFresh = false).bytes())
    }

    @Test
    fun use_zeroesThePassphraseAfterwards() {
        val passphrase = manager().loadOrCreate(canStartFresh = true)
        lateinit var held: ByteArray

        passphrase.use { held = it.bytes() } // the same array SQLCipher would receive

        assertTrue(held.all { it == 0.toByte() })
        assertTrue(passphrase.isWiped)
        assertThrows(IllegalStateException::class.java) { passphrase.bytes() }
    }

    @Test
    fun use_zeroesEvenWhenOpeningThrows() {
        val passphrase = manager().loadOrCreate(canStartFresh = true)
        lateinit var held: ByteArray

        runCatching { passphrase.use { held = it.bytes(); error("open failed") } }

        assertTrue(held.all { it == 0.toByte() })
    }

    @Test
    fun toString_neverShowsKeyMaterial() {
        val passphrase = manager().loadOrCreate(canStartFresh = true)
        val bytes = passphrase.bytes()
        val text = passphrase.toString()
        val hex = bytes.joinToString("") { "%02x".format(it) }

        assertEquals("Passphrase(<redacted>)", text)
        assertFalse(text.contains(hex.take(8), ignoreCase = true))
        assertFalse(text.contains(bytes.contentToString()))
    }

    @Test
    fun exceptionMessage_namesOnlyTheReason() {
        manager().loadOrCreate(canStartFresh = true)
        provider.createKey()

        val e = assertThrows(DatabaseKeyException::class.java) { manager().loadOrCreate(canStartFresh = false) }
        assertEquals("Database key unavailable: KEY_INVALID", e.message)
    }
}
