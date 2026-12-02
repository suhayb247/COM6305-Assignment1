package com.eastwest.hospicecare.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A patient (PATIENT in the data model). Synthetic data only.
 *
 * Unique indexes on hospiceNumber and nhsFormatNumber block duplicates at the
 * database level (US-03), even if a caller forgets to check first.
 *
 * Date-only fields (dateOfBirth, referralDate, admissionDate) store
 * LocalDate.toEpochDay(), the number of days since 1970-01-01. A day count has no
 * time zone, so a birthday cannot shift by a day when the device's zone changes.
 * Timestamps (createdAt, updatedAt) store epoch milliseconds.
 */
@Entity(
    tableName = "patient",
    indices = [
        Index(value = ["hospiceNumber"], unique = true),
        Index(value = ["nhsFormatNumber"], unique = true),
        Index(value = ["status"]), // default lists filter on status (US-05)
    ],
)
data class Patient(
    @PrimaryKey val id: String, // random UUID
    val hospiceNumber: String, // generated on registration (US-03)
    val nhsFormatNumber: String, // 10 digits, mod-11 valid (Validators)
    val firstName: String,
    val lastName: String,
    val dateOfBirth: Long, // epoch day
    val phone: String,
    val address: String,
    val referralDate: Long, // epoch day
    val admissionDate: Long, // epoch day
    val status: PatientStatus = PatientStatus.ACTIVE,
    val createdAt: Long, // epoch millis
    val updatedAt: Long, // epoch millis
) {
    // Keeps names, NHS number and address out of any accidental log output (SR-10).
    override fun toString(): String = "Patient(id=$id, status=$status)"
}
