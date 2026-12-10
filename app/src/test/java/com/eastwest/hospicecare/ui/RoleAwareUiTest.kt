package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.NextOfKinDetails
import com.eastwest.hospicecare.data.PatientDetails
import com.eastwest.hospicecare.data.SaveResult
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.ui.patients.PatientDetailViewModel
import com.eastwest.hospicecare.ui.patients.PatientFormViewModel
import com.eastwest.hospicecare.ui.patients.PatientListViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/**
 * US-10 role-aware navigation: each role sees only the buttons it may use, and a
 * route typed in directly shows "no access" instead of data. Synthetic data only.
 */
class RoleAwareUiTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val env = PatientTestEnv()
    private lateinit var patientId: String

    @Before
    fun setUp() = runBlocking<Unit> {
        env.loginAs(Role.RECEPTIONIST)
        val result = env.repository.register(
            PatientDetails("Ada", "Example", "9990000018", LocalDate.of(1940, 1, 1), "07700 900123",
                "1 Sample Street", LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 25)),
            NextOfKinDetails("Kin Example", "Daughter", "07700 900456"),
        )
        patientId = (result as SaveResult.Saved).patientId
        env.loginAs(Role.NURSE, "nurse-1")
        env.loginAs(Role.ADMIN)
        env.repository.addToCareTeam(patientId, "nurse-1")
    }

    private fun listVm() = PatientListViewModel(env.repository, env.sessionManager, env.policy)
    private fun formVm(id: String?) = PatientFormViewModel(env.repository, env.clock, id, env.policy, env.sessionManager)
    private fun detailVm() = PatientDetailViewModel(env.repository, patientId, env.policy, env.sessionManager).apply { load() }

    @Test
    fun admin_seesStaffButton_butNotRegisterEditOrArchive() {
        env.loginAs(Role.ADMIN)
        assertTrue(listVm().canManageStaff)
        assertFalse(listVm().canRegister)
        val detail = detailVm().state.value
        assertFalse(detail.canEdit)
        assertFalse(detail.canArchive)
        assertTrue(detail.canManageCareTeam)
    }

    @Test
    fun receptionist_canRegisterAndArchive_butNotManageStaffOrCareTeam() {
        env.loginAs(Role.RECEPTIONIST)
        assertTrue(listVm().canRegister)
        assertFalse(listVm().canManageStaff)
        val detail = detailVm().state.value
        assertTrue(detail.canArchive)
        assertFalse(detail.canManageCareTeam)
    }

    @Test
    fun nurse_typingRegisterRoute_seesNoAccess() {
        env.loginAs(Role.NURSE, "nurse-1")
        assertFalse(listVm().canRegister)
        assertTrue(formVm(null).state.value.accessDenied)
    }

    @Test
    fun nurse_editForm_hasNextOfKinReadOnly() {
        env.loginAs(Role.NURSE, "nurse-1")
        val state = formVm(patientId).state.value
        assertFalse(state.accessDenied)
        assertFalse(state.canEditNextOfKin)
    }

    @Test
    fun hca_cannotOpenEditForm() {
        env.loginAs(Role.HCA, "hca-1")
        assertTrue(formVm(patientId).state.value.accessDenied)
    }
}
