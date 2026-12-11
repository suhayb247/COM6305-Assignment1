package com.eastwest.hospicecare.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Schema changes between database versions. Each one upgrades an existing phone's
 * database in place, so no patient or staff row is lost (no destructive fallback).
 *
 * The SQL is copied exactly from the createSql that Room generated in
 * app/schemas/.../<version>.json. If it differed even slightly, Room's schema check on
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

/**
 * v2 -> v3: adds the appointment and visit tables (US-11, US-12, US-13, R2).
 * Existing rows are untouched. appointment is created first because visit has a
 * foreign key to it.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `appointment` (" +
                "`id` TEXT NOT NULL, `patientId` TEXT NOT NULL, `staffId` TEXT NOT NULL, " +
                "`startTime` INTEGER NOT NULL, `endTime` INTEGER NOT NULL, `type` TEXT NOT NULL, " +
                "`location` TEXT NOT NULL, `status` TEXT NOT NULL, `createdBy` TEXT NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`patientId`) REFERENCES `patient`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`staffId`) REFERENCES `staff`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`createdBy`) REFERENCES `staff`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_appointment_staffId_startTime` ON `appointment` (`staffId`, `startTime`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_appointment_patientId_startTime` ON `appointment` (`patientId`, `startTime`)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_appointment_createdBy` ON `appointment` (`createdBy`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `visit` (" +
                "`id` TEXT NOT NULL, `appointmentId` TEXT NOT NULL, `checkIn` INTEGER NOT NULL, " +
                "`checkOut` INTEGER, `outcome` TEXT, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`appointmentId`) REFERENCES `appointment`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_visit_appointmentId` ON `visit` (`appointmentId`)")
    }
}

/**
 * v3 -> v4: adds the append-only audit_log table (US-18, R2). Existing rows are
 * untouched, and the trail starts empty: there is no history to back-fill.
 * AUTOINCREMENT (from autoGenerate) means an id is never reused, so the ids show
 * the order in which entries were written.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `audit_log` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                "`actorId` TEXT, `action` TEXT NOT NULL, `entityType` TEXT, `entityId` TEXT, " +
                "`outcome` TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_log_timestamp` ON `audit_log` (`timestamp`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_log_actorId` ON `audit_log` (`actorId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_audit_log_action` ON `audit_log` (`action`)")
    }
}

/**
 * v4 -> v5: adds the versioned care_record table (US-14, US-15, US-16, R3).
 * Existing rows are untouched and the table starts empty. It references patient,
 * staff and itself (supersedesId), all of which exist already. The UNIQUE index on
 * supersedesId means a version can be replaced only once (a straight history).
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `care_record` (" +
                "`id` TEXT NOT NULL, `patientId` TEXT NOT NULL, `authorId` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                "`content` TEXT NOT NULL, `painScore` INTEGER, `version` INTEGER NOT NULL, `supersedesId` TEXT, " +
                "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`patientId`) REFERENCES `patient`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`authorId`) REFERENCES `staff`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`supersedesId`) REFERENCES `care_record`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_care_record_patientId_createdAt` ON `care_record` (`patientId`, `createdAt`)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_care_record_authorId` ON `care_record` (`authorId`)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_care_record_supersedesId` ON `care_record` (`supersedesId`)")
    }
}
