package com.eastwest.hospicecare.security

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/**
 * Looks after the database passphrase (US-17, SR-06; 05-architecture section 3).
 *
 * First run: makes 32 random bytes with SecureRandom, encrypts ("wraps") them with
 * an AES-256-GCM key from [keyProvider] (Android Keystore in the app) and saves only
 * the ciphertext and the IV in [wrappedFile]. Every later start: reads the file and
 * decrypts it with the same Keystore key.
 *
 * The plaintext passphrase is never written to disk. Without the Keystore key,
 * which cannot leave this phone, the saved file is useless.
 *
 * GCM is authenticated encryption: it adds a 16-byte tag, and decryption checks
 * it. A changed byte in the ciphertext or the IV, or the wrong key, makes decrypt
 * throw (AEADBadTagException) instead of returning a wrong passphrase.
 */
class KeyManager(
    private val keyProvider: WrappingKeyProvider,
    // App: noBackupFilesDir, which is app-private and never copied by backup or
    // device transfer, so the wrapped key cannot reach a device that lacks its Keystore key.
    private val wrappedFile: File,
    private val random: SecureRandom = SecureRandom(),
) {

    /**
     * Returns the passphrase, creating it on first run. The caller must [Passphrase.wipe]
     * it after opening the database (or call `use { }`).
     *
     * [canStartFresh]: true only when there is no encrypted database on disk, so no
     * data depends on the old key. Then a missing or unusable key is replaced by a
     * new one. When it is false the same problem throws [DatabaseKeyException]: a new
     * key could not open the existing database, and it must never be replaced by an
     * empty or unencrypted one.
     */
    fun loadOrCreate(canStartFresh: Boolean): Passphrase {
        if (!wrappedFile.exists()) {
            if (!canStartFresh) throw DatabaseKeyException(DatabaseKeyException.Reason.WRAPPED_KEY_MISSING)
            return create()
        }
        return try {
            unwrap()
        } catch (e: DatabaseKeyException) {
            if (!canStartFresh) throw e
            create() // nothing is encrypted with the lost key yet, so a new one is safe
        }
    }

    private fun create(): Passphrase {
        val key = keyProvider.createKey()
        val plain = ByteArray(PASSPHRASE_BYTES).also(random::nextBytes)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            // No IV passed in: the cipher picks a random one (Keystore insists on it).
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(AAD)
            val ciphertext = cipher.doFinal(plain)
            writeAtomically(iv = cipher.iv, ciphertext = ciphertext)
        } catch (e: GeneralSecurityException) {
            plain.fill(0)
            throw DatabaseKeyException(DatabaseKeyException.Reason.KEYSTORE_ERROR, e)
        } catch (e: IOException) {
            plain.fill(0)
            throw DatabaseKeyException(DatabaseKeyException.Reason.STORAGE_ERROR, e)
        }
        return Passphrase(plain)
    }

    private fun unwrap(): Passphrase {
        val (iv, ciphertext) = try {
            read()
        } catch (e: IOException) {
            throw DatabaseKeyException(DatabaseKeyException.Reason.WRAPPED_KEY_CORRUPT, e)
        }
        // getKey() itself can throw if Keystore has invalidated the key, so it is inside the try.
        try {
            val key = keyProvider.getKey()
                ?: throw DatabaseKeyException(DatabaseKeyException.Reason.KEYSTORE_KEY_MISSING)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(AAD)
            return Passphrase(cipher.doFinal(ciphertext))
        } catch (e: GeneralSecurityException) {
            // AEADBadTagException (tampered file, wrong key), KeyPermanentlyInvalidatedException,
            // UnrecoverableKeyException and similar all land here.
            throw DatabaseKeyException(DatabaseKeyException.Reason.KEY_INVALID, e)
        }
    }

    /**
     * File layout: format version (1 byte), IV length (1 byte), IV, ciphertext + GCM tag.
     * Written to a temporary file and then renamed, so a crash mid-write leaves the
     * old file or the new one, never half of one.
     */
    private fun writeAtomically(iv: ByteArray, ciphertext: ByteArray) {
        wrappedFile.parentFile?.mkdirs()
        val tmp = File(wrappedFile.path + ".tmp")
        DataOutputStream(tmp.outputStream()).use { out ->
            out.writeByte(FORMAT_VERSION)
            out.writeByte(iv.size)
            out.write(iv)
            out.write(ciphertext)
        }
        // ATOMIC_MOVE: the rename happens all at once. REPLACE_EXISTING: overwrite an old file.
        Files.move(tmp.toPath(), wrappedFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun read(): Pair<ByteArray, ByteArray> {
        DataInputStream(wrappedFile.inputStream()).use { input ->
            if (input.readUnsignedByte() != FORMAT_VERSION) throw IOException("Unknown key file format")
            val ivLength = input.readUnsignedByte()
            if (ivLength !in MIN_IV_BYTES..MAX_IV_BYTES) throw IOException("Bad IV length")
            val iv = ByteArray(ivLength).also(input::readFully)
            val ciphertext = input.readBytes()
            if (ciphertext.size != PASSPHRASE_BYTES + TAG_BITS / 8) throw IOException("Bad ciphertext length")
            return iv to ciphertext
        }
    }

    companion object {
        const val PASSPHRASE_BYTES = 32 // 256 bits
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val FORMAT_VERSION = 1
        private const val MIN_IV_BYTES = 12 // the GCM standard IV size
        private const val MAX_IV_BYTES = 16

        // Additional authenticated data: not secret, but bound into the tag. The
        // ciphertext only decrypts as "the HospiceCare database passphrase, version 1",
        // never as some other value wrapped with the same key.
        private val AAD = "hospicecare-db-passphrase-v1".toByteArray(Charsets.US_ASCII)

        const val WRAPPED_FILE_NAME = "db_passphrase.wrapped"
    }
}

/**
 * The database key cannot be produced. The message names only the reason, never
 * key material; the error screen shows [reason] (05-architecture: fail safely).
 */
class DatabaseKeyException(val reason: Reason, cause: Throwable? = null) :
    Exception("Database key unavailable: $reason", cause) {

    enum class Reason {
        WRAPPED_KEY_MISSING, // an encrypted database exists but its wrapped key file does not
        WRAPPED_KEY_CORRUPT, // the wrapped key file is unreadable or the wrong length
        KEYSTORE_KEY_MISSING, // the Keystore key is gone (Keystore reset, restore onto another device)
        KEY_INVALID, // decryption failed: tampered file, wrong or invalidated key
        KEYSTORE_ERROR, // Keystore refused to create or use the key
        STORAGE_ERROR, // could not write the wrapped key file
        DATABASE_REJECTED_KEY, // the key unwrapped, but SQLCipher could not open the database with it
        MIGRATION_FAILED, // copying the old unencrypted database into an encrypted one failed
    }
}
