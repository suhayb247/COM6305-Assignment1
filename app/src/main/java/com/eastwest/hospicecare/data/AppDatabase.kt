package com.eastwest.hospicecare.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.eastwest.hospicecare.data.dao.AppointmentDao
import com.eastwest.hospicecare.data.dao.AuditLogDao
import com.eastwest.hospicecare.data.dao.CareRecordDao
import com.eastwest.hospicecare.data.dao.CareTeamDao
import com.eastwest.hospicecare.data.dao.NextOfKinDao
import com.eastwest.hospicecare.data.dao.PatientDao
import com.eastwest.hospicecare.data.dao.StaffDao
import com.eastwest.hospicecare.data.dao.VisitDao
import com.eastwest.hospicecare.data.entity.Appointment
import com.eastwest.hospicecare.data.entity.AuditLog
import com.eastwest.hospicecare.data.entity.CareRecord
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.Visit

/**
 * The Room database. Since R3 (US-17) the file is encrypted with SQLCipher:
 * [build] takes SQLCipher's open-helper factory, and entities and DAOs are unchanged.
 * EncryptedDatabaseOpener is the only caller in the app.
 *
 * Each table in the data model arrives with its release, with a version bump and
 * a migration.
 */
@Database(
    entities = [
        Staff::class, Patient::class, NextOfKin::class, CareTeam::class, Appointment::class, Visit::class,
        AuditLog::class, CareRecord::class,
    ],
    // 2: care_team table (US-04). 3: appointment and visit tables (US-11 to US-13).
    // 4: audit_log table (US-18). 5: care_record table (US-14 to US-16). See Migrations.kt.
    version = 5,
    exportSchema = true, // writes app/schemas/<version>.json (see app/build.gradle.kts)
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun staffDao(): StaffDao
    abstract fun patientDao(): PatientDao
    abstract fun nextOfKinDao(): NextOfKinDao
    abstract fun careTeamDao(): CareTeamDao
    abstract fun appointmentDao(): AppointmentDao
    abstract fun visitDao(): VisitDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun careRecordDao(): CareRecordDao

    companion object {
        const val DB_NAME = "hospicecare.db"

        /**
         * Builds the database. AppContainer keeps one instance for the whole app.
         *
         * [openHelperFactory]: SQLCipher's SupportOpenHelperFactory, holding the passphrase.
         *
         * Journal mode TRUNCATE instead of Room's default WAL: SQLCipher keeps a
         * reference to the passphrase array and keys every new connection with it.
         * WAL lets SQLite open extra reader connections later, which would find the
         * array already wiped (zeros) and fail. TRUNCATE uses a single connection,
         * opened once at start-up, so the passphrase can be wiped straight after.
         * The cost, no concurrent reads during a write, does not matter at this size.
         *
         * Not used, on purpose: fallbackToDestructiveMigration(). It would silently
         * wipe patient records on a schema change; a missing migration should crash
         * loudly during development instead.
         */
        fun build(
            context: Context,
            openHelperFactory: SupportSQLiteOpenHelper.Factory,
            name: String = DB_NAME,
        ): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .openHelperFactory(openHelperFactory)
                .setJournalMode(JournalMode.TRUNCATE)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5) // upgrade older installs without losing data
                .build()
    }
}
