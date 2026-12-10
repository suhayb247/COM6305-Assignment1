package com.eastwest.hospicecare.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema changes between database versions. Each one upgrades an existing phone's
 * database in place, so no patient or staff row is lost (no destructive fallback).
 *
 * The SQL is copied exactly from the createSql that Room generated in
 * app/schemas/.../2.json. If it differed even slightly, Room's schema check on
 * opening the database (and MigrationTest) would fail, so the two cannot drift.
 */

/** v1 -> v2: adds the care_team table for need-to-know scoping (US-04, R2). */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `care_team` (" +
                "`patientId` TEXT NOT NULL, `staffId` TEXT NOT NULL, " +
                "PRIMARY KEY(`patientId`, `staffId`), " +
                "FOREIGN KEY(`patientId`) REFERENCES `patient`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`staffId`) REFERENCES `staff`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_care_team_staffId` ON `care_team` (`staffId`)")
    }
}
