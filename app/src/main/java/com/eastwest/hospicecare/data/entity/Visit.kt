package com.eastwest.hospicecare.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * The record that a visit happened (VISIT in the data model, US-13).
 *
 * - Created at check-in; checkOut and outcome are filled in at check-out.
 * - appointmentId has a UNIQUE index: the data model says an appointment results
 *   in at most one visit, so a second check-in for the same appointment fails in
 *   SQLite as well as in the repository.
 * - Times are epoch milliseconds from the device clock, not typed in, so a visit
 *   record cannot be backdated from the form.
 */
@Entity(
    tableName = "visit",
    foreignKeys = [
        ForeignKey(
            entity = Appointment::class,
            parentColumns = ["id"],
            childColumns = ["appointmentId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index(value = ["appointmentId"], unique = true)],
)
data class Visit(
    @PrimaryKey val id: String,
    val appointmentId: String,
    val checkIn: Long,
    /** Null while the visit is in progress. */
    val checkOut: Long? = null,
    /** Free-text outcome notes (clinical content). Null until check-out. */
    val outcome: String? = null,
) {
    // Outcome notes are clinical: never print them (SR-10).
    override fun toString(): String = "Visit(id=$id, checkedOut=${checkOut != null})"
}
