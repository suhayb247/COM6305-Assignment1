package com.eastwest.hospicecare.security

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Where the AES-256-GCM key that wraps the database passphrase comes from.
 *
 * An interface so KeyManager can be unit tested on the JVM: the tests pass a
 * software key (plain javax.crypto), the app passes [AndroidKeystoreKeyProvider].
 * KeyManager's own encrypt/decrypt code is the same in both cases.
 */
interface WrappingKeyProvider {
    /** The existing key, or null if there is none (first run, or the key was deleted). */
    fun getKey(): SecretKey?

    /** Generates a new key, replacing any old one under the same name. */
    fun createKey(): SecretKey

    fun deleteKey()
}

/**
 * The real key, held by Android Keystore (05-architecture section 3).
 *
 * What we get back from Keystore is only a handle: the key material never enters
 * the app's memory and cannot be exported. Encrypting and decrypting happen inside
 * the Keystore service, or in StrongBox (a separate secure chip) where the phone has
 * one. So a copy of the app's files is useless on another device.
 */
class AndroidKeystoreKeyProvider(
    private val alias: String = DEFAULT_ALIAS,
) : WrappingKeyProvider {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    override fun getKey(): SecretKey? =
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey

    override fun createKey(): SecretKey {
        // StrongBox first (Android 9+ and only on phones with the chip). Many emulators
        // and mid-range phones have none, and then generateKey() throws
        // StrongBoxUnavailableException. We then make the same key in the normal
        // hardware-backed Keystore (the TEE) instead; it is still non-exportable.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generate(strongBox = true)
            } catch (e: StrongBoxUnavailableException) {
                // No StrongBox on this device: fall through to the TEE.
            } catch (e: ProviderException) {
                // Some devices report StrongBox but fail to use it. Same fallback.
            }
        }
        return generate(strongBox = false)
    }

    override fun deleteKey() {
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    private fun generate(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE) // GCM needs no padding
            // Keystore picks a fresh random IV for every encryption and refuses one
            // supplied by the app, so an IV can never be reused by mistake.
            .setRandomizedEncryptionRequired(true)
            // No setUserAuthenticationRequired: the database must open before anyone
            // logs in. Biometric re-authentication (US-19) uses a separate key.
            .apply { if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setIsStrongBoxBacked(true) }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_ALIAS = "hospicecare_db_passphrase_wrap"
    }
}
