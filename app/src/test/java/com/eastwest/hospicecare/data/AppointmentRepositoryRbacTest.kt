package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.AppointmentField
import com.eastwest.hospicecare.domain.AppointmentRules
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * US-11, US-12 and the appointment rows of the RBAC matrix, called directly on
 * the repository with no screen involved.
 */
class AppointmentRepositoryRbacTest {

    private val f = AppointmentTestFixture()
    private val repo get() = f.appointments

    @Before
    fun setUp() = runTest { f.setUp() }

    // ---- Who may book (matrix: Appointments row) ---------------------------------

    @Test
    fun receptionist_booksForAnyPatient() = runTest {
        f.env.loginAs(Role.RECEPTIONIST)
        assertTrue(repo.book(f.draft(f.onTeam, "nurse-1", 10, 11)) is BookingResult.Saved)
        assertTrue(repo.book(f.draft(f.offTeam, "nurse-2", 10, 11)) is BookingResult.Saved)
    }

    @Test
    fun nurse_booksOnlyForCareTeamPatients() = runTest {
        f.env.loginAs(Role.NURSE, "nurse-1")
        assertTrue(repo.book(f.draft(f.onTeam, "nurse-1", 10, 11)) is BookingResult.Saved)
        assertDenied { repo.book(f.draft(f.offTeam, "nurse-1", 12, 13)) }
        assertEquals(1, f.env.appointmentDao.rows.size)
    }

    @Test
    fun hca_cannotBook() = runTest {
        f.env.loginAs(Role.HCA, "hca-1")
        assertDenied { repo.book(f.draft(f.onTeam, "hca-1", 10, 11)) }
        assertDenied { repo.bookableStaff() }
        assertTrue(f.env.appointmentDao.rows.isEmpty())
    }

    @Test
    fun admin_isReadOnly() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "nurse-1")
        f.env.loginAs(Role.ADMIN)
        assertEquals(1, repo.observeAppointments().first().size)
        assertEquals(id, repo.getAppointment(id).id)
        assertDenied { repo.book(f.draft(f.onTeam, "nurse-1", 12, 13)) }
        assertDenied { repo.reschedule(id, f.draft(f.onTeam, "nurse-1", 12, 13)) }
        assertDenied { repo.cancel(id) }
    }

    @Test
    fun onlyReceptionist_cancels_andNothingIsDeleted() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "nurse-1")
        f.env.loginAs(Role.NURSE, "nurse-1")
        assertDenied { repo.cancel(id) }
        f.env.loginAs(Role.RECEPTIONIST)
        assertTrue(repo.cancel(id) is BookingResult.Saved)
        assertEquals(AppointmentStatus.CANCELLED, f.env.appointmentDao.rows.getValue(id).status)
        // Cancelled frees the slot.
        assertTrue(repo.book(f.draft(f.onTeam, "nurse-1", 10, 11)) is BookingResult.Saved)
    }

    // ---- Who may read ------------------------------------------------------------

    @Test
    fun hca_readsOnlyOwnAppointments() = runTest {
        val mine = f.bookAsReceptionist(f.onTeam, "hca-1", 10, 11)
        val colleagues = f.bookAsReceptionist(f.onTeam, "nurse-1", 12, 13) // same patient, on hca-1's team
        f.env.loginAs(Role.HCA, "hca-1")
        assertEquals(listOf(mine), repo.observeAppointments().first().map { it.id })
        assertEquals(mine, repo.getAppointment(mine).id)
        assertDenied { repo.getAppointment(colleagues) }
    }

    @Test
    fun nurse_listShowsOnlyCareTeamPatients() = runTest {
        val visible = f.bookAsReceptionist(f.onTeam, "hca-1", 10, 11) // a colleague's booking, patient on team
        val hidden = f.bookThenRemoveFromTeam(f.offTeam, "nurse-1", 12, 13) // assigned to nurse-1, but patient off team
        f.env.loginAs(Role.NURSE, "nurse-1")
        assertEquals(listOf(visible), repo.observeAppointments().first().map { it.id })
        assertDenied { repo.getAppointment(hidden) }
    }

    @Test
    fun unknownId_looksTheSameAsForbidden() = runTest {
        f.env.loginAs(Role.RECEPTIONIST)
        assertDenied { repo.getAppointment("no-such-id") }
    }

    @Test
    fun filters_byDateAndPatient() = runTest {
        val a = f.bookAsReceptionist(f.onTeam, "nurse-1", 10, 11)
        val b = f.bookAsReceptionist(f.offTeam, "nurse-2", 14, 15)
        assertEquals(listOf(a), repo.observeAppointments(patientId = f.onTeam).first().map { it.id })
        assertEquals(listOf(b), repo.observeAppointments(from = f.at(12), to = f.at(23)).first().map { it.id })
    }

    // ---- Rules and conflicts (US-11, US-12) ----------------------------------------

    @Test
    fun conflict_blocksAndShowsTheClash() = runTest {
        val existing = f.bookAsReceptionist(f.onTeam, "nurse-1", 10, 11)
        f.env.careTeamDao.insert(CareTeam(f.offTeam, "nurse-1")) // nurse-1 cares for both patients
        val result = repo.book(f.draft(f.offTeam, "nurse-1", 10, 12)) // same staff, other patient
        assertTrue(result is BookingResult.Conflict)
        val clash = (result as BookingResult.Conflict).clashes.single()
        assertEquals(existing, clash.appointmentId)
        assertTrue(clash.sameStaff)
        assertEquals("Example, Ada", clash.patientLabel)
        assertEquals(1, f.env.appointmentDao.rows.size)
    }

    @Test
    fun conflict_hidesPatientNameTheUserMayNotSee() = runTest {
        f.bookThenRemoveFromTeam(f.offTeam, "nurse-1", 10, 11) // nurse-1 is busy with a patient off their team
        f.env.loginAs(Role.NURSE, "nurse-1")
        val result = repo.book(f.draft(f.onTeam, "nurse-1", 10, 11)) as BookingResult.Conflict
        assertEquals("Another patient", result.clashes.single().patientLabel)
    }

    @Test
    fun backToBack_allowed_andEditIgnoresItself() = runTest {
        val first = f.bookAsReceptionist(f.onTeam, "nurse-1", 10, 11)
        assertTrue(repo.book(f.draft(f.onTeam, "nurse-1", 11, 12)) is BookingResult.Saved)
        // Moving the 10:00 booking to 09:00-10:00 overlaps only its own old time.
        assertTrue(repo.reschedule(first, f.draft(f.onTeam, "nurse-1", 9, 10)) is BookingResult.Saved)
    }

    @Test
    fun rules_endAfterStart_notInPast_activeCareStaff() = runTest {
        f.env.loginAs(Role.RECEPTIONIST)
        fun errors(r: BookingResult) = (r as BookingResult.Invalid).errors

        assertTrue(AppointmentField.END in errors(repo.book(f.draft(f.onTeam, "nurse-1", 11, 10))))
        val past = f.draft(f.onTeam, "nurse-1", 10, 11).copy(start = f.clock.millis() - 60_000)
        assertTrue(AppointmentField.START in errors(repo.book(past)))
        assertTrue(AppointmentField.STAFF in errors(repo.book(f.draft(f.onTeam, "receptionist", 10, 11))))
        f.env.staffDao.rows["nurse-2"] = f.env.staffDao.rows.getValue("nurse-2").copy(
            status = com.eastwest.hospicecare.data.entity.StaffStatus.DISABLED,
        )
        assertTrue(AppointmentField.STAFF in errors(repo.book(f.draft(f.onTeam, "nurse-2", 10, 11))))
        assertTrue(f.env.appointmentDao.rows.isEmpty())
    }

    // ---- Booked staff must be on the patient's care team (R2 fix) -------------------

    @Test
    fun book_staffNotOnCareTeam_isRejectedOnTheStaffField() = runTest {
        f.env.loginAs(Role.RECEPTIONIST)
        val result = repo.book(f.draft(f.onTeam, "nurse-2", 10, 11)) // nurse-2 is on offTeam's team only
        assertEquals(AppointmentRules.NOT_ON_CARE_TEAM, (result as BookingResult.Invalid).errors[AppointmentField.STAFF])
        assertTrue(f.env.appointmentDao.rows.isEmpty())
    }

    @Test
    fun book_staffOnCareTeam_isAccepted() = runTest {
        f.env.loginAs(Role.RECEPTIONIST)
        assertTrue(repo.book(f.draft(f.onTeam, "nurse-1", 10, 11)) is BookingResult.Saved)
        assertTrue(repo.book(f.draft(f.onTeam, "hca-1", 12, 13)) is BookingResult.Saved)
    }

    @Test
    fun reschedule_toStaffNotOnCareTeam_isRejected_andRowUnchanged() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "nurse-1", 10, 11)
        val result = repo.reschedule(id, f.draft(f.onTeam, "nurse-2", 10, 11))
        assertEquals(AppointmentRules.NOT_ON_CARE_TEAM, (result as BookingResult.Invalid).errors[AppointmentField.STAFF])
        assertEquals("nurse-1", f.env.appointmentDao.rows.getValue(id).staffId)
    }

    @Test
    fun book_afterStaffRemovedFromTeam_isRejected() = runTest {
        f.env.loginAs(Role.ADMIN)
        f.env.repository.removeFromCareTeam(f.onTeam, "nurse-1")
        f.env.loginAs(Role.RECEPTIONIST)
        val result = repo.book(f.draft(f.onTeam, "nurse-1", 10, 11))
        assertEquals(AppointmentRules.NOT_ON_CARE_TEAM, (result as BookingResult.Invalid).errors[AppointmentField.STAFF])
    }

    @Test
    fun inactiveStaff_showsTheStatusMessage_notTheCareTeamOne() = runTest {
        f.env.loginAs(Role.RECEPTIONIST)
        f.env.staffDao.rows["nurse-1"] = f.env.staffDao.rows.getValue("nurse-1").copy(
            status = com.eastwest.hospicecare.data.entity.StaffStatus.DISABLED,
        )
        val errors = (repo.book(f.draft(f.onTeam, "nurse-1", 10, 11)) as BookingResult.Invalid).errors
        assertEquals("This staff member's account is not active", errors[AppointmentField.STAFF])
    }
}
