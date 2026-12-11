package com.eastwest.hospicecare.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** The four kinds of care record in the data model (CARE_RECORD.type). */
enum class CareRecordType { OBSERVATION, SYMPTOM, NOTE, CARE_PLAN }

/**
 * One version of one care record (CARE_RECORD in 05-architecture-data-model.md,
 * US-14, US-15, US-16). The columns are exactly the ones in the data model.
 *
 * Versioning (US-15, threat T03, MUC-08): a row is NEVER updated or deleted.
 * An amendment is a NEW row with [version] + 1 whose [supersedesId] points at the
 * row it replaces. The first version has version 1 and supersedesId null. So
 * every earlier version stays readable, with its own author and time.
 *
 * - Foreign keys: the patient and author must exist; supersedesId must point at a
 *   real earlier care record (a self-reference). RESTRICT, because nothing is
 *   ever deleted anyway.
 * - Index (patientId, createdAt): the timeline query, newest first. It also
 *   covers the patientId foreign key.
 * - Index authorId: so Room does not warn about an unindexed foreign key.
 * - UNIQUE index supersedesId: a version can be replaced only ONCE, so the
 *   history is a single line and two people amending the same version at the
 *   same moment cannot fork it. SQLite allows many NULLs in a unique index, so
 *   any number of first versions is fine.
 */
@Entity(
    tableName = "care_record",
    foreignKeys = [
        ForeignKey(entity = Patient::class, parentColumns = ["id"], childColumns = ["patientId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = Staff::class, parentColumns = ["id"], childColumns = ["authorId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = CareRecord::class, parentColumns = ["id"], childColumns = ["supersedesId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index(value = ["patientId", "createdAt"]),
        Index(value = ["authorId"]),
        Index(value = ["supersedesId"], unique = true),
    ],
)
data class CareRecord(
    @PrimaryKey val id: String,
    val patientId: String,
    /** The staff member who wrote THIS version (accountability). */
    val authorId: String,
    val type: CareRecordType,
    /** The clinical text. For observations and the care plan, labelled lines (see CareRecordRules). */
    val content: String,
    /** 0 to 10, observations only; null when not assessed or for other types. */
    val painScore: Int?,
    val version: Int,
    /** The version this one replaces; null for version 1. */
    val supersedesId: String?,
    /** Epoch milliseconds from the device clock, never typed in. */
    val createdAt: Long,
) {
    // Clinical content: never print it (SR-10).
    override fun toString(): String = "CareRecord(id=$id, type=$type, version=$version)"
}

/**
 * A care record as the screens show it: the row plus the author's display name
 * and role, joined from staff in SQL. No username, email or password fields.
 */
data class CareRecordRow(
    val id: String,
    val patientId: String,
    val authorId: String,
    val authorName: String,
    val authorRole: Role,
    val type: CareRecordType,
    val content: String,
    val painScore: Int?,
    val version: Int,
    val supersedesId: String?,
    val createdAt: Long,
) {
    override fun toString(): String = "CareRecordRow(id=$id, type=$type, version=$version)"
}
