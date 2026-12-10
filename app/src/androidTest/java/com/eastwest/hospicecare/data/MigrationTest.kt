package com.eastwest.hospicecare.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the migrations on a real SQLite database (instrumented: needs a phone or
 * emulator, run with ./gradlew :app:connectedDebugAndroidTest).
 *
 * Each test:
 * 1. Builds an old-version database from schemas/<n>.json and adds synthetic rows.
 * 2. Migrates. runMigrationsAndValidate also checks every table and index against
 *    the target schema JSON, so a typo in the migration SQL fails here.
 * 3. Checks the existing rows survived and the new tables work.
 *
 * 1 -> 3 runs both migrations in a row: the path an R1 install takes when it
 * updates straight to R2.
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

    @Test
    fun migrate2To3_keepsDataAndAddsAppointmentAndVisit() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            insertStaffAndPatient(db)
            db.execSQL("INSERT INTO care_team (patientId, staffId) VALUES ('p1', 's1')")
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_2_3)

        db.query("SELECT COUNT(*) FROM care_team").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        insertAppointmentAndVisit(db)
        db.close()
    }

    @Test
    fun migrate1To3_fullPath() {
        helper.createDatabase(TEST_DB, 1).use { db -> insertStaffAndPatient(db) }

        val db = helper.runMigrationsAndValidate(TEST_DB, 3, true, MIGRATION_1_2, MIGRATION_2_3)

        db.query("SELECT COUNT(*) FROM patient").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.query("SELECT COUNT(*) FROM staff").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        db.execSQL("INSERT INTO care_team (patientId, staffId) VALUES ('p1', 's1')")
        insertAppointmentAndVisit(db)
        db.close()
    }

    private fun insertStaffAndPatient(db: SupportSQLiteDatabase) {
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

    /** The new tables accept rows, and the visit's unique appointmentId index works. */
    private fun insertAppointmentAndVisit(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT INTO appointment (id, patientId, staffId, startTime, endTime, type, location, status, " +
                "createdBy, createdAt, updatedAt) VALUES " +
                "('a1', 'p1', 's1', 1000, 2000, 'HOME_VISIT', 'Test location', 'BOOKED', 's1', 0, 0)",
        )
        db.execSQL("INSERT INTO visit (id, appointmentId, checkIn) VALUES ('v1', 'a1', 1500)")
        db.query("SELECT COUNT(*) FROM visit").use { it.moveToFirst(); assertEquals(1, it.getInt(0)) }
        val secondCheckIn = runCatching {
            db.execSQL("INSERT INTO visit (id, appointmentId, checkIn) VALUES ('v2', 'a1', 1600)")
        }
        assertTrue("one visit per appointment", secondCheckIn.isFailure)
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
    }
}
