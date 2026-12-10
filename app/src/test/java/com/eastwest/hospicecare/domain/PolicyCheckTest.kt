package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.Role
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scope rules of PolicyCheck.require, beyond the role grid. */
class PolicyCheckTest {

    // One fake care team: the nurse "n1" cares for patient "p1" only.
    private val policy = PolicyCheck(isOnCareTeam = { patientId, staffId -> patientId == "p1" && staffId == "n1" })
    private val nurse = Session("n1", "Nurse", Role.NURSE)

    @Test
    fun noSession_isDenied() = runTest {
        assertTrue(policy.require(null, Permission.PATIENT_READ) is Decision.Denied)
    }

    @Test
    fun careTeamScope_allowsPatientOnTeam() = runTest {
        assertEquals(Decision.Allowed, policy.require(nurse, Permission.PATIENT_READ, "p1"))
    }

    @Test
    fun careTeamScope_deniesPatientOffTeam() = runTest {
        assertTrue(policy.require(nurse, Permission.PATIENT_READ, "p2") is Decision.Denied)
    }

    @Test
    fun allScope_ignoresCareTeam() = runTest {
        val receptionist = Session("r1", "Reception", Role.RECEPTIONIST)
        assertEquals(Decision.Allowed, policy.require(receptionist, Permission.PATIENT_READ, "p2"))
    }

    private val hca = Session("h1", "HCA", Role.HCA)

    @Test
    fun ownScope_allowsOwnAppointment() = runTest {
        assertEquals(Decision.Allowed, policy.require(hca, Permission.VISIT_RECORD, "p9", ownerStaffId = "h1"))
    }

    @Test
    fun ownScope_deniesSomeoneElsesAppointment() = runTest {
        assertTrue(policy.require(hca, Permission.VISIT_RECORD, "p1", ownerStaffId = "h2") is Decision.Denied)
    }

    @Test
    fun ownScope_withPatientButNoOwner_failsClosed() = runTest {
        assertTrue(policy.require(hca, Permission.VISIT_RECORD, "p1") is Decision.Denied)
    }

    @Test
    fun careTeamScope_ownerAloneIsNotEnough() = runTest {
        // A nurse assigned to an appointment for a patient off their team is still denied:
        // CARE_TEAM scope checks the patient, not the assignment.
        assertTrue(policy.require(nurse, Permission.VISIT_RECORD, "p2", ownerStaffId = "n1") is Decision.Denied)
        assertTrue(policy.require(nurse, Permission.VISIT_RECORD, null, ownerStaffId = "n1") is Decision.Denied)
    }

    @Test
    fun receptionist_cannotReadCareData() = runTest {
        val receptionist = Session("r1", "Reception", Role.RECEPTIONIST)
        listOf(Permission.CARE_RECORD_READ, Permission.CARE_PLAN_READ).forEach {
            assertTrue(policy.require(receptionist, it, "p1") is Decision.Denied)
        }
    }

    @Test(expected = AccessDeniedException::class)
    fun orThrow_throwsOnDenied() {
        Decision.Denied("x").orThrow()
    }
}
