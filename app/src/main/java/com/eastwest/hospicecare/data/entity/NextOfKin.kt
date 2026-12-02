package com.eastwest.hospicecare.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A patient's next of kin (NEXT_OF_KIN in the data model). One patient can have several.
 *
 * The foreign key means SQLite refuses a next of kin whose patientId does not
 * exist. RESTRICT also blocks deleting a patient who still has next-of-kin rows;
 * patients are archived, never deleted (US-05), so this is a second safeguard.
 *
 * patientId has an index because every lookup is "next of kin for this patient".
 * Without it SQLite would scan the whole table, and Room warns at compile time.
 */
@Entity(
    tableName = "next_of_kin",
    foreignKeys = [
        ForeignKey(
            entity = Patient::class,
            parentColumns = ["id"],
            childColumns = ["patientId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["patientId"])],
)
data class NextOfKin(
    @PrimaryKey val id: String, // random UUID
    val patientId: String,
    val name: String,
    val relationship: String,
    val phone: String,
) {
    override fun toString(): String = "NextOfKin(id=$id, patientId=$patientId)"
}
