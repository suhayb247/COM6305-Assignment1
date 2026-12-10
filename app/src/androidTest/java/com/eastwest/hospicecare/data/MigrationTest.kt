package com.eastwest.hospicecare.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs MIGRATION_1_2 on a real SQLite database (instrumented: needs a phone or
 * emulator, run with ./gradlew :app:connectedDebugAndroidTest).
 *
 * 1. Build a version-1 database from schemas/1.json and add one staff member and
 *    one patient (synthetic data).
 * 2. Migrate to version 2. runMigrationsAndValidate also checks every table and
 *    index against schemas/2.json, so a typo in the migration SQL fails here.
 * 3. Check the existing rows survived and the new care_team table works.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    @Test
    fun migrate1To2_keepsDataAndAddsCareTeam() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO staff (id, username, email, displayName, role, status, passwordHash, salt, " +
                    "failedAttempts, createdAt, updatedAt) VALUES " +
                    "('s1', 'test.nurse', 'nurse@example.test', 'Test Nurse', 'NURSE', 'ACTIVE', 'h', 's', 0, 0, 0)",
            )
            db.execSQL(
                "INSERT INTO patient (id, hospiceNumber, nhsFormatNumber, firstName, lastName, dateOfBirth, " +
                    "phone, address, referralDate, admissionDate, status, createdAt, updatedAt) VALUES " +
                    "('p1', 'HC-000001', '9990000018', 'Test', 'Patient', 0, '07700900000', '1 Test St', 0, 0, " +
                    "'ACTIVE', 0, 0)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, MIGRATION_1_2)

        db.query("SELECT COUNT(*) FROM patient").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM staff").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.execSQL("INSERT INTO care_team (patientId, staffId) VALUES ('p1', 's1')")
        db.query("SELECT COUNT(*) FROM care_team").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
    }
}
