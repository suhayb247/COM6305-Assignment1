package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.entity.AppointmentType
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.ui.PatientTestEnv
import org.junit.Assert.fail
import java.time.LocalDate

/**
 * Shared set-up for the appointment and visit tests (synthetic data only):
 *  - patients "onTeam" and "offTeam", registered by a Receptionist
 *  - nurse-1 and hca-1 on onTeam's care team; nurse-2 on offTeam's; hca-2 on no team
 *  - the clock is 2026-12-02 09:00 UTC; [at] gives a time tomorrow
 */
class AppointmentTestFixture {
    val clock = MutableClock()
    val env = PatientTestEnv(clock)
    val appointments get() = env.appointments
    val visits get() = env.visits
    lateinit var onTeam: String
    lateinit var offTeam: String

    suspend fun setUp() {
        env.loginAs(Role.RECEPTIONIST)
        onTeam = register("Ada", "Example", "9990000018")
        offTeam = register("Bea", "Sample", "9990000026")
        listOf("nurse-1" to Role.NURSE, "nurse-2" to Role.NURSE, "hca-1" to Role.HCA, "hca-2" to Role.HCA)
            .forEach { (id, role) -> env.loginAs(role, id) }
        env.loginAs(Role.ADMIN)
        env.repository.addToCareTeam(onTeam, "nurse-1")
        env.repository.addToCareTeam(onTeam, "hca-1")
        env.repository.addToCareTeam(offTeam, "nurse-2")
    }

    private suspend fun register(first: String, last: String, nhs: String): String {
        val result = env.repository.register(
            PatientDetails(first, last, nhs, LocalDate.of(1940, 1, 1), "07700 900123", "1 Sample Street",
                LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 25)),
            NextOfKinDetails("Kin Example", "Daughter", "07700 900456"),
        )
        return (result as SaveResult.Saved).patientId
    }

    /** Epoch millis for [hour]:[minute] UTC tomorrow (2026-12-03). */
    fun at(hour: Int, minute: Int = 0): Long =
        clock.now.plusSeconds(24 * 3600L + (hour - 9) * 3600L + minute * 60L).toEpochMilli()

    fun draft(patientId: String, staffId: String, startHour: Int, endHour: Int) =
        AppointmentDraft(patientId, staffId, at(startHour), at(endHour), AppointmentType.HOME_VISIT, "Patient's home")

    /** Books as a Receptionist and returns the new id; leaves the Receptionist logged in. */
    suspend fun bookAsReceptionist(patientId: String, staffId: String, startHour: Int = 10, endHour: Int = 11): String {
        env.loginAs(Role.RECEPTIONIST)
        return (appointments.book(draft(patientId, staffId, startHour, endHour)) as BookingResult.Saved).appointmentId
    }

    /**
     * An appointment whose staff member has since left the patient's care team.
     * Booking now requires team membership, so the only way to get one is to
     * book while they are on the team and then remove them (written straight to
     * the fake table, so nothing else is affected). Used to test that care-team
     * scope is checked against the team as it is NOW, not at booking time.
     */
    suspend fun bookThenRemoveFromTeam(patientId: String, staffId: String, startHour: Int = 10, endHour: Int = 11): String {
        env.careTeamDao.insert(CareTeam(patientId, staffId))
        val id = bookAsReceptionist(patientId, staffId, startHour, endHour)
        env.careTeamDao.remove(patientId, staffId)
        return id
    }
}

/** Fails the test unless [block] throws AccessDeniedException. */
suspend fun assertDenied(block: suspend () -> Unit) {
    try {
        block()
        fail("Expected AccessDeniedException")
    } catch (expected: AccessDeniedException) {
        // denied, as required
    }
}
