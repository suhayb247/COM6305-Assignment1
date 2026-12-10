package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffStatus
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/** The inputs on the booking form, so an error can be shown under the right one. */
enum class AppointmentField { PATIENT, STAFF, DATE, START, END, TYPE, LOCATION }

/**
 * Booking and visit rules (US-11, US-13, SR-09). Plain Kotlin with the current
 * time passed in, so they run in fast JVM tests. The repositories call these, so
 * the same rules apply whatever screen or test calls them. Messages never echo
 * the user's input.
 */
object AppointmentRules {

    const val LOCATION_MAX_LENGTH = 200
    const val OUTCOME_MAX_LENGTH = 2000

    /** Shown under the staff picker when the chosen person is not on the patient's care team. */
    const val NOT_ON_CARE_TEAM = "This staff member is not on the patient's care team. Add them to the team first, or choose someone on it."

    /** Roles that give care, and so can be booked for an appointment. */
    val CARE_ROLES = setOf(Role.CLINICIAN, Role.NURSE, Role.HCA)

    // Same allow-list as an address: a location is often the patient's home.
    private val LOCATION_REGEX = Regex("^[\\p{L}0-9 ,.'\\-/#]+$")

    // 24-hour time such as 09:30 or 9:30. STRICT rejects 24:00 and 09:60.
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm").withResolverStyle(ResolverStyle.STRICT)

    fun parseTime(input: String): LocalTime? =
        try {
            LocalTime.parse(input.trim(), TIME)
        } catch (e: DateTimeParseException) {
            null
        }

    /**
     * End after start, and (for a new booking, or an edit that moves the start)
     * the start not in the past. An edit that keeps its start time may stay in
     * the past, for example to correct the location of yesterday's visit.
     */
    fun validateTimes(start: Long, end: Long, now: Long, checkNotPast: Boolean): Map<AppointmentField, String> {
        val errors = mutableMapOf<AppointmentField, String>()
        if (end <= start) errors[AppointmentField.END] = "End time must be after the start time"
        if (checkNotPast && start < now) errors[AppointmentField.START] = "Start time cannot be in the past"
        return errors
    }

    /** Only an ACTIVE Clinician, Nurse or HCA can be booked. */
    fun validateStaff(staff: Staff?): String? = when {
        staff == null || staff.role !in CARE_ROLES -> "Choose a Clinician, Nurse or Healthcare Assistant"
        staff.status != StaffStatus.ACTIVE -> "This staff member's account is not active"
        else -> null
    }

    fun validateLocation(input: String): ValidationResult = when {
        input.isBlank() -> ValidationResult.Invalid("Location is required")
        input.length > LOCATION_MAX_LENGTH ->
            ValidationResult.Invalid("Location must be $LOCATION_MAX_LENGTH characters or fewer")
        !LOCATION_REGEX.matches(input) -> ValidationResult.Invalid("Use letters, numbers, spaces and , . ' - / # only")
        else -> ValidationResult.Valid
    }

    /** Visit outcome notes: required at check-out, free text, length-limited. */
    fun validateOutcome(input: String): ValidationResult = when {
        input.isBlank() -> ValidationResult.Invalid("Outcome notes are required to check out")
        input.length > OUTCOME_MAX_LENGTH ->
            ValidationResult.Invalid("Outcome notes must be $OUTCOME_MAX_LENGTH characters or fewer")
        else -> ValidationResult.Valid
    }

    /** US-13: check-out must be strictly after check-in. */
    fun validateCheckOut(checkIn: Long, checkOut: Long): ValidationResult =
        if (checkOut > checkIn) ValidationResult.Valid
        else ValidationResult.Invalid("Check-out must be after check-in")
}
