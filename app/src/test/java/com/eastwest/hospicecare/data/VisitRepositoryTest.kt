package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.Role
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** US-13 and the visits row of the RBAC matrix, including the HCA's OWN scope. */
class VisitRepositoryTest {

    private val f = AppointmentTestFixture()
    private val visits get() = f.visits

    @Before
    fun setUp() = runTest { f.setUp() }

    @Test
    fun hca_recordsVisitOnlyOnOwnAppointment() = runTest {
        val own = f.bookAsReceptionist(f.onTeam, "hca-1", 10, 11)
        val colleagues = f.bookAsReceptionist(f.onTeam, "nurse-1", 12, 13) // hca-1 is on this patient's team
        f.env.loginAs(Role.HCA, "hca-1")
        assertEquals(VisitResult.Done, visits.checkIn(own))
        assertDenied { visits.checkIn(colleagues) }
        assertDenied { visits.getVisit(colleagues) }
    }

    @Test
    fun hca_otherHcasAppointment_denied() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "hca-1")
        f.env.loginAs(Role.HCA, "hca-2")
        assertDenied { visits.checkIn(id) }
    }

    @Test
    fun checkOut_mustBeAfterCheckIn() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "nurse-1")
        f.env.loginAs(Role.NURSE, "nurse-1")
        visits.checkIn(id)
        // Same instant: not after check-in.
        assertTrue(visits.checkOut(id, "Comfortable") is VisitResult.Rejected)
        // Clock moved back (for example the phone's time was changed).
        f.clock.advanceMinutes(-5)
        assertTrue(visits.checkOut(id, "Comfortable") is VisitResult.Rejected)
        assertNull(f.env.visitDao.findForAppointment(id)!!.checkOut)
        assertEquals(AppointmentStatus.BOOKED, f.env.appointmentDao.rows.getValue(id).status)
    }

    @Test
    fun checkInThenOut_completesAppointment() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "nurse-1")
        f.env.loginAs(Role.NURSE, "nurse-1")
        assertEquals(VisitResult.Done, visits.checkIn(id))
        assertTrue(visits.checkIn(id) is VisitResult.Rejected) // only once
        f.clock.advanceMinutes(45)
        assertTrue(visits.checkOut(id, "  ") is VisitResult.Rejected) // outcome required
        assertEquals(VisitResult.Done, visits.checkOut(id, "Comfortable, pain settled."))
        assertEquals(AppointmentStatus.COMPLETED, f.env.appointmentDao.rows.getValue(id).status)
        val view = visits.getVisit(id)!!
        assertEquals(45 * 60_000L, view.checkOut!! - view.checkIn)
        assertEquals("Comfortable, pain settled.", view.outcome)
    }

    @Test
    fun nurse_offCareTeam_denied() = runTest {
        val id = f.bookThenRemoveFromTeam(f.offTeam, "nurse-1")
        f.env.loginAs(Role.NURSE, "nurse-1") // assigned, but the patient is not on their team
        assertDenied { visits.checkIn(id) }
    }

    @Test
    fun receptionistAndAdmin_seeTimesOnly_andCannotRecord() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "nurse-1")
        f.env.loginAs(Role.NURSE, "nurse-1")
        visits.checkIn(id)
        f.clock.advanceMinutes(30)
        visits.checkOut(id, "Comfortable")

        for (role in listOf(Role.RECEPTIONIST, Role.ADMIN)) {
            f.env.loginAs(role)
            val view = visits.getVisit(id)
            assertNotNull(view!!.checkOut)
            assertNull(view.outcome)
            assertTrue(view.outcomeHidden)
            assertDenied { visits.checkIn(id) }
        }
    }

    @Test
    fun cancelledAppointment_cannotBeCheckedIn() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "nurse-1")
        f.appointments.cancel(id)
        f.env.loginAs(Role.NURSE, "nurse-1")
        assertTrue(visits.checkIn(id) is VisitResult.Rejected)
    }
}
