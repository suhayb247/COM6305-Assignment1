package com.eastwest.hospicecare.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One booking of a staff member with a patient (APPOINTMENT in the data model, US-11).
 *
 * - Times are epoch milliseconds (UTC instants), so a booking means the same
 *   moment whatever time zone the phone is in. The UI converts to local time.
 * - status: cancelling changes the status; rows are never deleted (matrix: no
 *   hard delete), so the history of who was booked when is kept.
 * - Foreign keys: patientId, staffId and createdBy must point to real rows.
 *   RESTRICT blocks deleting a parent; nothing is ever deleted anyway.
 * - Indexes: (staffId, startTime) and (patientId, startTime) serve the conflict
 *   query (US-12) and the lists; each also covers its foreign key. createdBy has
 *   its own index so Room does not warn about an unindexed foreign key.
 */
@Entity(
    tableName = "appointment",
    foreignKeys = [
        ForeignKey(entity = Patient::class, parentColumns = ["id"], childColumns = ["patientId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = Staff::class, parentColumns = ["id"], childColumns = ["staffId"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(entity = Staff::class, parentColumns = ["id"], childColumns = ["createdBy"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index(value = ["staffId", "startTime"]),
        Index(value = ["patientId", "startTime"]),
        Index(value = ["createdBy"]),
    ],
)
data class Appointment(
    @PrimaryKey val id: String,
    val patientId: String,
    val staffId: String,
    val startTime: Long,
    val endTime: Long,
    val type: AppointmentType,
    /** Where the visit happens, for example "Patient's home" or "Day hospice room 2". */
    val location: String,
    val status: AppointmentStatus,
    /** The staff member who booked it (accountability). */
    val createdBy: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    // The location can be a patient's address: keep it out of logs and crash reports (SR-10).
    override fun toString(): String = "Appointment(id=$id, status=$status)"
}

/**
 * An appointment as the lists and detail screen show it: the booking plus the
 * patient's name and the staff member's display name, joined in SQL. Carries no
 * staff username, email or password fields.
 */
data class AppointmentRow(
    val id: String,
    val patientId: String,
    val patientFirstName: String,
    val patientLastName: String,
    val staffId: String,
    val staffName: String,
    val startTime: Long,
    val endTime: Long,
    val type: AppointmentType,
    val location: String,
    val status: AppointmentStatus,
) {
    override fun toString(): String = "AppointmentRow(id=$id, status=$status)"
}
