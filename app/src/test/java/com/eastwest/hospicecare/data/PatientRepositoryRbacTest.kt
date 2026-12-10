package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.Decision
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.ui.PatientTestEnv
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/**
 * US-04 and US-10: the repository itself refuses, even when it is called directly
 * with no screen involved (the "deep link / test harness" bypass in the threat
 * model, T11/T15, MUC-02). All patients and staff are synthetic.
 */
class PatientRepositoryRbacTest {

    private lateinit var env: PatientTestEnv
    private val repo get() = env.repository
    private lateinit var onTeam: String // patient the nurse cares for
    private lateinit var offTeam: String // patient the nurse does not care for

    @Before
    fun setUp() = runTest {
        env = PatientTestEnv()
        env.loginAs(Role.RECEPTIONIST)
        onTeam = register("Ada", "Example", "9990000018")
        offTeam = register("Bea", "Sample", "9990000026")
        env.loginAs(Role.NURSE, "nurse-1")
        env.loginAs(Role.ADMIN)
        repo.addToCareTeam(onTeam, "nurse-1")
    }

    private suspend fun register(first: String, last: String, nhs: String): String {
        val result = repo.register(
            PatientDetails(first, last, nhs, LocalDate.of(1940, 1, 1), "07700 900123", "1 Sample Street",
                LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 25)),
            NextOfKinDetails("Kin Example", "Daughter", "07700 900456"),
        )
        return (result as SaveResult.Saved).patientId
    }

    /** Fails the test unless [block] throws AccessDeniedException. */
    private suspend fun assertDenied(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected AccessDeniedException")
        } catch (expected: AccessDeniedException) {
            // denied, as required
        }
    }

    // ---- Need-to-know (US-04) ----------------------------------------------------

    @Test
    fun nurse_cannotOpenPatientOutsideCareTeam_evenCallingRepositoryDirectly() = runTest {
        env.loginAs(Role.NURSE, "nurse-1")
        assertDenied { repo.getPatient(offTeam) }
        assertDenied { repo.getNextOfKin(offTeam) }
        assertDenied { repo.observeCareTeam(offTeam).first() }
    }

    @Test
    fun nurse_canOpenPatientOnCareTeam() = runTest {
        env.loginAs(Role.NURSE, "nurse-1")
        assertNotNull(repo.getPatient(onTeam))
    }

    @Test
    fun nurse_listShowsOnlyCareTeamPatients() = runTest {
        env.loginAs(Role.NURSE, "nurse-1")
        assertEquals(listOf(onTeam), repo.observeActivePatients().first().map { it.id })
    }

    @Test
    fun nurse_deniedForUnknownPatient_sameAsForOtherPatients() = runTest {
        // Same answer whether or not the ID exists, so IDs cannot be probed.
        env.loginAs(Role.NURSE, "nurse-1")
        assertDenied { repo.getPatient("no-such-patient") }
    }

    @Test
    fun nurse_removedFromTeam_losesAccess() = runTest {
        env.loginAs(Role.ADMIN)
        repo.removeFromCareTeam(onTeam, "nurse-1")
        env.loginAs(Role.NURSE, "nurse-1")
        assertDenied { repo.getPatient(onTeam) }
        assertTrue(repo.observeActivePatients().first().isEmpty())
    }

    @Test
    fun nurse_canEditDemographics_butNotNextOfKin() = runTest {
        env.loginAs(Role.NURSE, "nurse-1")
        val details = PatientDetails("Ada", "Example", "9990000018", LocalDate.of(1940, 1, 1),
            "07700 900999", "2 New Street", LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 25))
        val sameKin = NextOfKinDetails("Kin Example", "Daughter", "07700 900456")
        assertTrue(repo.update(onTeam, details, sameKin) is SaveResult.Saved)

        assertDenied { repo.update(onTeam, details, sameKin.copy(phone = "07700 900000")) }
    }

    // ---- Receptionist: demographics only (MUC-02) ---------------------------------

    @Test
    fun receptionist_seesDemographicsOfAllPatients() = runTest {
        env.loginAs(Role.RECEPTIONIST)
        assertEquals(2, repo.observeActivePatients().first().size)
        assertNotNull(repo.getPatient(offTeam))
    }

    @Test
    fun receptionist_cannotReadCareData_orManageCareTeam() = runTest {
        env.loginAs(Role.RECEPTIONIST)
        // Care records arrive in R3 (US-14); until then the policy check is what a
        // care-record repository will call, so prove it says no here.
        listOf(Permission.CARE_RECORD_READ, Permission.CARE_PLAN_READ).forEach {
            assertTrue(env.policy.require(env.sessionManager.current.value, it, onTeam) is Decision.Denied)
        }
        assertDenied { repo.addToCareTeam(onTeam, "nurse-1") }
        assertDenied { repo.assignableStaff(onTeam) }
    }

    // ---- Other roles ------------------------------------------------------------------

    @Test
    fun admin_canReadButCannotRegisterOrArchive() = runTest {
        env.loginAs(Role.ADMIN)
        assertNotNull(repo.getPatient(offTeam))
        assertDenied { register("Cal", "Test", "9990000034") }
        assertDenied { repo.archive(offTeam, PatientStatus.DISCHARGED) }
    }

    @Test
    fun clinician_cannotAddThemselvesToAnotherTeam() = runTest {
        env.loginAs(Role.CLINICIAN, "doc-1")
        assertDenied { repo.addToCareTeam(offTeam, "doc-1") }
    }

    @Test
    fun clinician_onTeam_canAddColleague() = runTest {
        env.loginAs(Role.HCA, "hca-1") // creates the accounts
        env.loginAs(Role.CLINICIAN, "doc-1")
        env.loginAs(Role.ADMIN)
        repo.addToCareTeam(onTeam, "doc-1") // Admin puts the doctor on the team

        env.loginAs(Role.CLINICIAN, "doc-1")
        repo.addToCareTeam(onTeam, "hca-1")
        assertEquals(setOf("nurse-1", "doc-1", "hca-1"), repo.observeCareTeam(onTeam).first().map { it.staffId }.toSet())
    }

    @Test(expected = IllegalArgumentException::class)
    fun receptionistAccount_cannotBeAddedToCareTeam() = runTest {
        env.loginAs(Role.RECEPTIONIST, "rec-2")
        env.loginAs(Role.ADMIN)
        repo.addToCareTeam(onTeam, "rec-2")
    }

    @Test
    fun noSession_isDenied() = runTest {
        env.sessionManager.logout()
        assertDenied { repo.getPatient(onTeam) }
        assertDenied { repo.observeActivePatients().first() }
    }
}
