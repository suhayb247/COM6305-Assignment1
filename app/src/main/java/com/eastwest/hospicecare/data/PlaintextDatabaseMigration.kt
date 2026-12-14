package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.security.DatabaseKeyException
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One-off upgrade for installs from R1/R2, whose hospicecare.db is plain SQLite
 * (US-17). Copies everything into a new encrypted file, checks the copy, then puts
 * the copy in place of the plaintext file. No data loss and no destructive fallback:
 * if any step fails, the plaintext file is left exactly as it was and the next app
 * start tries again.
 *
 * Steps (SQLCipher's documented method, sqlcipher_export):
 * 1. Open the plaintext file with SQLCipher and an empty key (= no encryption) and
 *    fold any WAL file into it (checkpoint), so the main file holds every row.
 * 2. ATTACH a new file with the passphrase as KEY: that file is encrypted.
 * 3. sqlcipher_export copies every table, index, trigger and row into it.
 * 4. Copy user_version (Room's schema version), so Room's migrations still know
 *    which version the data is at.
 * 5. Verify: open the new file on its own, with the key, and compare row counts
 *    table by table.
 * 6. Atomically rename the new file over the plaintext one.
 *
 * A crash before step 6 leaves the complete plaintext file and a half-made temporary
 * file, which the next attempt deletes first. A crash after step 6 leaves only the
 * encrypted file. The wrapped key was saved before step 1, so the encrypted file is
 * never on disk without its key.
 *
 * Residual risk: the old plaintext blocks are released, not overwritten, and flash
 * storage cannot be reliably scrubbed from an app. Android's file-based encryption
 * still protects them while the phone is locked.
 */
internal object PlaintextDatabaseMigration {

    private const val ALIAS = "encrypted"
    private const val OPEN_FLAGS = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY

    fun migrate(plainFile: File, passphrase: ByteArray) {
        val tmp = File(plainFile.parentFile, plainFile.nameWithoutExtension + "-encrypting.db")
        deleteWithSidecars(tmp) // left over from an earlier attempt that crashed

        try {
            val expectedCounts: Map<String, Long>
            val version: Int

            // An empty ByteArray: SQLCipher skips keying, so this reads plain SQLite.
            // CREATE_IF_NECESSARY: an ATTACHed database is opened with the main connection's
            // flags, so without it ATTACH cannot create the new encrypted file (SQLITE_CANTOPEN).
            // It cannot create plainFile itself: we are only called when that file exists.
            SQLiteDatabase.openDatabase(plainFile.path, ByteArray(0), null, OPEN_FLAGS, null, null)
                .use { plain ->
                    checkpoint(plain)
                    version = plain.version
                    expectedCounts = rowCounts(plain)

                    // Bound parameters: the file path and the key are never pasted into the SQL text.
                    plain.execSQL("ATTACH DATABASE ? AS $ALIAS KEY ?", arrayOf<Any>(tmp.path, passphrase))
                    plain.rawExecSQL("SELECT sqlcipher_export('$ALIAS')")
                    plain.execSQL("PRAGMA $ALIAS.user_version = $version") // an Int, not user input
                    plain.execSQL("DETACH DATABASE $ALIAS")
                }

            // Verify with a fresh connection, as the app will open it: this proves the key works.
            SQLiteDatabase.openDatabase(tmp.path, passphrase, null, SQLiteDatabase.OPEN_READWRITE, null, null)
                .use { encrypted ->
                    check(encrypted.version == version) { "user_version not copied" }
                    check(rowCounts(encrypted) == expectedCounts) { "row counts differ" }
                }
            check(!SqliteHeader.isPlaintext(tmp)) { "copy is not encrypted" }

            // Old journal files belong to the plaintext file; after the checkpoint they hold
            // nothing, and next to the encrypted file they would be misread.
            deleteSidecars(plainFile)
            deleteSidecars(tmp)
            Files.move(tmp.toPath(), plainFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            deleteWithSidecars(tmp) // never leave a half-made copy; the plaintext file is untouched
            throw DatabaseKeyException(DatabaseKeyException.Reason.MIGRATION_FAILED, e)
        }
    }

    /** Folds the WAL into the main file. Fails if another connection holds it (busy). */
    private fun checkpoint(db: SQLiteDatabase) {
        db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { c ->
            if (c.moveToFirst()) check(c.getInt(0) == 0) { "database busy, cannot checkpoint" }
        }
    }

    /**
     * Row count of every table. The one place SQL is built from text: a table name
     * cannot be a bound parameter. The names come from sqlite_master (the database's
     * own schema, never user input) and are quoted as identifiers. android_metadata is
     * skipped because SQLCipher rewrites its locale row on every open.
     */
    private fun rowCounts(db: SQLiteDatabase): Map<String, Long> {
        val names = mutableListOf<String>()
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite\\_%' ESCAPE '\\' " +
                "AND name != 'android_metadata' ORDER BY name",
            null,
        ).use { c -> while (c.moveToNext()) names += c.getString(0) }
        return names.associateWith { name ->
            val quoted = "\"" + name.replace("\"", "\"\"") + "\""
            db.rawQuery("SELECT COUNT(*) FROM $quoted", null).use { c -> c.moveToFirst(); c.getLong(0) }
        }
    }

    private fun deleteSidecars(db: File) {
        for (suffix in listOf("-journal", "-wal", "-shm")) File(db.path + suffix).delete()
    }

    private fun deleteWithSidecars(db: File) {
        db.delete()
        deleteSidecars(db)
    }
}
