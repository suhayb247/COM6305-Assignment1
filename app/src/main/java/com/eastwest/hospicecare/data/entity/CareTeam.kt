package com.eastwest.hospicecare.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * One staff member on one patient's care team (CARE_TEAM in the data model).
 *
 * This table is what "need-to-know" (US-04) means in code: a Clinician, Nurse or
 * HCA only sees and opens patients that have a row here with their staffId.
 *
 * - Composite primary key (patientId, staffId): the same person cannot be on the
 *   same team twice.
 * - Foreign keys: a row cannot point to a patient or staff member that does not
 *   exist. RESTRICT blocks deleting either parent; nothing is ever deleted anyway.
 * - Index on staffId: "which patients is this nurse caring for?" is the patient
 *   list query, so it must not scan the whole table. patientId needs no extra
 *   index because it is the first column of the primary key.
 *
 * There are no names or clinical details here, only two IDs.
 */
@Entity(
    tableName = "care_team",
    primaryKeys = ["patientId", "staffId"],
    foreignKeys = [
        ForeignKey(
            entity = Patient::class,
            parentColumns = ["id"],
            childColumns = ["patientId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = Staff::class,
            parentColumns = ["id"],
            childColumns = ["staffId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["staffId"])],
)
data class CareTeam(
    val patientId: String,
    val staffId: String,
)

/**
 * A care-team member as shown on the patient screen: only the name and role,
 * never the staff member's username, email or password fields.
 */
data class CareTeamMember(
    val staffId: String,
    val displayName: String,
    val role: Role,
)
