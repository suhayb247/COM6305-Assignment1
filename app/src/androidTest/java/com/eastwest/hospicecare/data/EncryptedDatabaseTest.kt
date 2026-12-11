package com.eastwest.hospicecare.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.security.AndroidKeystoreKeyProvider
import com.eastwest.hospicecare.security.DatabaseKeyException
import com.eastwest.hospicecare.security.KeyManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * US-17 / SR-06 on a real device: the file on disk is encrypted, plain SQLite
 * cannot read it, the app can, and an R1/R2 plaintext database is upgraded without
 * losing rows.
 *
 * Safe for demo data: every test uses its own file name and its own Keystore
 * alias, never hospicecare.db or the app's real key, and deletes both afterwards.
 */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private val provider = AndroidKeystoreKeyProvider(alias = TEST_ALIAS)
    private val wrappedFile get() = File(context.cacheDir, "test_db_passphrase.wrapped")
    private val dbFile get() = context.getDatabasePath(TEST_DB)

    // A new KeyManager each time, as after an app restart.
    private fun opener() = EncryptedDatabaseOpener(context, KeyManager(provider, wrappedFile), TEST_DB)

    private fun staff(id: String) = Staff(
        id = id, username = id, email = "$id@example.test", displayName = "Test $id", role = Role.NURSE,
        status = StaffStatus.ACTIVE, passwordHash = "x", salt = "x", createdAt = 0, updatedAt = 0,
    )

    @Before
    @After
    fun cleanUp() {
        context.deleteDatabase(TEST_DB) // also removes -journal, -wal and -shm
        File(dbFile.parentFile, "enc-test-encrypting.db").delete()
        wrappedFile.delete()
        provider.deleteKey()
    }

    @Test
    fun fileOnDisk_doesNotStartWithSqliteHeader() = runBlocking<Unit> {
        opener().open().apply { staffDao().insert(staff("s1")) }.close()

        val header = dbFile.inputStream().use { input -> ByteArray(16).also { input.read(it) } }
        assertFalse(header.contentEquals("SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)))
        assertFalse(SqliteHeader.isPlaintext(dbFile))
    }

    @Test
    fun plainSqlite_cannotOpenTheFile() = runBlocking<Unit> {
        opener().open().apply { staffDao().insert(staff("s1")) }.close()
        val before = dbFile.readBytes()

        // Android's own SQLite, as an attacker with the pulled file would use (sqlite3).
        // The no-op error handler matters: the default one deletes "corrupt" files.
        assertThrows(SQLiteException::class.java) {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY) { }.use { db ->
                db.rawQuery("SELECT COUNT(*) FROM sqlite_master", null).use { it.moveToFirst() }
            }
        }
        assertArrayEquals(before, dbFile.readBytes()) // and the attempt changed nothing
    }

    @Test
    fun reopenThroughTheApp_dataSurvives() = runBlocking<Unit> {
        opener().open().apply { staffDao().insert(staff("s1")) }.close()

        val reopened = opener().open()
        try {
            assertNotNull(reopened.staffDao().findById("s1"))
        } finally {
            reopened.close()
        }
    }

    @Test
    fun keystoreKeyLost_failsSafelyAndKeepsTheFile() = runBlocking<Unit> {
        opener().open().apply { staffDao().insert(staff("s1")) }.close()
        val before = dbFile.readBytes()
        provider.deleteKey()

        val e = assertThrows(DatabaseKeyException::class.java) { opener().open() }

        assertEquals(DatabaseKeyException.Reason.KEYSTORE_KEY_MISSING, e.reason)
        assertArrayEquals(before, dbFile.readBytes()) // no unencrypted fallback, no deletion
    }

    @Test
    fun plaintextDatabase_isEncryptedInPlaceAndKeepsEveryRow() = runBlocking<Unit> {
        // An R2-style install: plain Room, no SQLCipher.
        Room.databaseBuilder(context, AppDatabase::class.java, TEST_DB).build().apply {
            staffDao().insert(staff("s1"))
            staffDao().insert(staff("s2"))
            staffDao().insert(staff("s3"))
        }.close()
        assertTrue(SqliteHeader.isPlaintext(dbFile))

        val db = opener().open()
        try {
            assertFalse(SqliteHeader.isPlaintext(dbFile)) // plaintext file replaced
            assertFalse(File(dbFile.parentFile, "enc-test-encrypting.db").exists()) // temp copy gone
            listOf("s1", "s2", "s3").forEach { assertNotNull(it, db.staffDao().findById(it)) }
        } finally {
            db.close()
        }
    }

    @Test
    fun plaintextVersion4_isEncryptedThenRoomMigratesItTo5() = runBlocking<Unit> {
        // An R2 build's schema (before care_record), made from schemas/4.json.
        helper.createDatabase(TEST_DB, 4).use { db ->
            db.execSQL(
                "INSERT INTO staff (id, username, email, displayName, role, status, passwordHash, salt, " +
                    "failedAttempts, createdAt, updatedAt) VALUES " +
                    "('s1', 'test.nurse', 'nurse@example.test', 'Test Nurse', 'NURSE', 'ACTIVE', 'h', 's', 0, 0, 0)",
            )
        }

        val db = opener().open()
        try {
            assertFalse(SqliteHeader.isPlaintext(dbFile))
            assertEquals(5, db.openHelper.readableDatabase.version) // MIGRATION_4_5 ran on the encrypted file
            assertNotNull(db.staffDao().findById("s1"))
            db.careRecordDao() // the v5 table is usable
        } finally {
            db.close()
        }
    }

    private companion object {
        const val TEST_DB = "enc-test.db"
        const val TEST_ALIAS = "hospicecare_test_db_wrap"
    }
}
