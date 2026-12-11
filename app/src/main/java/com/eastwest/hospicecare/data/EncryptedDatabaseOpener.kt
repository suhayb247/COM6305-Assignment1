package com.eastwest.hospicecare.data

import android.content.Context
import com.eastwest.hospicecare.security.DatabaseKeyException
import com.eastwest.hospicecare.security.KeyManager
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/**
 * Opens the SQLCipher-encrypted Room database (US-17, SR-06). Called once at app
 * start, off the main thread, by AppContainer.openDatabase().
 *
 * It never falls back to an unencrypted database: every problem with the key
 * throws [DatabaseKeyException] and the app shows an error screen instead.
 */
class EncryptedDatabaseOpener(
    private val context: Context,
    private val keyManager: KeyManager,
    // A separate name lets instrumented tests use their own file, never the real records.
    private val dbName: String = AppDatabase.DB_NAME,
) {

    fun open(): AppDatabase {
        // SQLCipher is native code; its classes fail until the .so library is loaded.
        System.loadLibrary("sqlcipher")

        val dbFile = context.getDatabasePath(dbName)
        val plaintext = SqliteHeader.isPlaintext(dbFile)
        val encryptedExists = dbFile.exists() && dbFile.length() > 0 && !plaintext

        // A new key is only allowed when no encrypted data depends on the old one.
        val passphrase = keyManager.loadOrCreate(canStartFresh = !encryptedExists)

        // use { } wipes the passphrase when this block ends, whether it returns or throws.
        passphrase.use { p ->
            if (plaintext) PlaintextDatabaseMigration.migrate(dbFile, p.bytes())

            val db = AppDatabase.build(context, SupportOpenHelperFactory(p.bytes()), dbName)
            try {
                // Open now, not on the first query: keys the connection, runs Room's
                // migrations, and must happen before the passphrase is wiped.
                db.openHelper.writableDatabase
            } catch (e: SQLiteNotADatabaseException) {
                db.close()
                // The key unwrapped but is not this database's key. Nothing is deleted:
                // SQLCipher's error handler never removes an encrypted file.
                throw DatabaseKeyException(DatabaseKeyException.Reason.DATABASE_REJECTED_KEY, e)
            } catch (e: Exception) {
                db.close()
                throw e
            }
            return db
        }
    }
}
