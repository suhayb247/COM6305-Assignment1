package com.eastwest.hospicecare.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.eastwest.hospicecare.data.dao.CareTeamDao
import com.eastwest.hospicecare.data.dao.NextOfKinDao
import com.eastwest.hospicecare.data.dao.PatientDao
import com.eastwest.hospicecare.data.dao.StaffDao
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.Staff

/**
 * The Room database. R1 uses plain SQLite. R3 (US-17) adds SQLCipher by passing
 * an encrypted open-helper factory to [build]; entities and DAOs stay the same.
 *
 * The other tables in the data model (care team, appointments, visits, care
 * records, audit log) arrive with their releases, each with a version bump and a
 * migration.
 */
@Database(
    entities = [Staff::class, Patient::class, NextOfKin::class, CareTeam::class],
    version = 2, // 2: care_team table (US-04, R2). See Migrations.kt.
    exportSchema = true, // writes app/schemas/<version>.json (see app/build.gradle.kts)
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun staffDao(): StaffDao
    abstract fun patientDao(): PatientDao
    abstract fun nextOfKinDao(): NextOfKinDao
    abstract fun careTeamDao(): CareTeamDao

    companion object {
        private const val DB_NAME = "hospicecare.db"

        /**
         * Builds the database. The caller (AppContainer, to be added) keeps one instance
         * for the whole app; opening several connections to one file wastes memory.
         *
         * Not used, on purpose: fallbackToDestructiveMigration(). It would silently
         * wipe patient records on a schema change; a missing migration should crash
         * loudly during development instead.
         */
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_1_2) // upgrades an R1 install without losing data
                .build()
    }
}
