package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.NextOfKinDetails
import com.eastwest.hospicecare.data.PatientDetails
import com.eastwest.hospicecare.data.SaveResult
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.ui.patients.PatientDetailViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/** US-04 care team on the patient screen, and US-10 denial handling. Synthetic data only. */
class PatientDetailViewModelTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val env = PatientTestEnv()
    private lateinit var patientId: String

    @Before
    fun setUp() = runBlocking<Unit> { // <Unit>: JUnit needs a void @Before
        env.loginAs(Role.RECEPTIONIST)
        val result = env.repository.register(
            PatientDetails("Ada", "Example", "9990000018", LocalDate.of(1940, 1, 1), "07700 900123",
                "1 Sample Street", LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 25)),
            NextOfKinDetails("Kin Example", "Daughter", "07700 900456"),
        )
        patientId = (result as SaveResult.Saved).patientId
        env.loginAs(Role.NURSE, "nurse-1")
        env.loginAs(Role.CLINICIAN, "doc-1")
    }

    private fun vm() = PatientDetailViewModel(env.repository, patientId, env.policy, env.sessionManager).apply { load() }

    @Test
    fun admin_addsNurseToCareTeam_andSeesIt() {
        env.loginAs(Role.ADMIN)
        val vm = vm()
        assertTrue(vm.state.value.canManageCareTeam)
        vm.loadAssignable()
        assertEquals(setOf("nurse-1", "doc-1"), vm.state.value.assignable.map { it.staffId }.toSet())
        vm.addToCareTeam("nurse-1")
        assertEquals(listOf("nurse-1"), vm.state.value.careTeam.map { it.staffId })
    }

    @Test
    fun nurseOffTeam_seesAccessDenied_andNoPatientData() {
        env.loginAs(Role.NURSE, "nurse-1")
        val state = vm().state.value
        assertTrue(state.accessDenied)
        assertNull(state.patient)
        assertTrue(state.nextOfKin.isEmpty())
    }

    @Test
    fun nurse_cannotManageCareTeam() {
        env.loginAs(Role.ADMIN)
        vm().addToCareTeam("nurse-1")
        env.loginAs(Role.NURSE, "nurse-1")
        val vm = vm()
        assertFalse(vm.state.value.accessDenied)
        assertFalse(vm.state.value.canManageCareTeam)
        vm.loadAssignable() // a direct call is still refused by the repository
        assertTrue(vm.state.value.accessDenied)
    }

    @Test
    fun clinicianRemovingThemselves_losesTheRecordAtOnce() {
        env.loginAs(Role.ADMIN)
        vm().addToCareTeam("doc-1")
        env.loginAs(Role.CLINICIAN, "doc-1")
        val vm = vm()
        assertEquals("Ada", vm.state.value.patient?.firstName)
        vm.removeFromCareTeam("doc-1")
        assertTrue(vm.state.value.accessDenied)
        assertNull(vm.state.value.patient)
    }
}
