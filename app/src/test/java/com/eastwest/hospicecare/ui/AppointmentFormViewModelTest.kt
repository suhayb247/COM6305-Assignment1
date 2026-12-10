package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.AppointmentTestFixture
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.AppointmentField
import com.eastwest.hospicecare.domain.AppointmentRules
import com.eastwest.hospicecare.ui.appointments.AppointmentFormViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * The booking form (US-11, US-12): inline errors, the clash message, and no
 * access for roles that cannot book. The repository tests prove the real control.
 */
class AppointmentFormViewModelTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val f = AppointmentTestFixture()

    @Before
    fun setUp() = runBlocking<Unit> { f.setUp() }

    private fun form(id: String? = null) = AppointmentFormViewModel(
        f.appointments, f.env.repository, f.clock, id, null, f.env.policy, f.env.sessionManager,
    )

    @Test
    fun hca_bookingForm_showsNoAccess() {
        f.env.loginAs(Role.HCA, "hca-1")
        assertTrue(form().state.value.accessDenied)
    }

    @Test
    fun conflict_isShownAndNothingSaved() = runBlocking<Unit> {
        f.bookAsReceptionist(f.onTeam, "nurse-1", 10, 11)
        f.env.careTeamDao.insert(CareTeam(f.offTeam, "nurse-1")) // so the clash, not the team rule, is what stops it
        val vm = form()
        vm.onChange(AppointmentField.PATIENT, f.offTeam)
        vm.onChange(AppointmentField.STAFF, "nurse-1")
        vm.onChange(AppointmentField.DATE, "03/12/2026")
        vm.onChange(AppointmentField.START, "10:30")
        vm.onChange(AppointmentField.END, "11:30")
        vm.onChange(AppointmentField.TYPE, "HOME_VISIT")
        vm.onChange(AppointmentField.LOCATION, "Patient's home")
        vm.save()
        val clash = vm.state.value.clashes.single()
        assertTrue(clash, clash.contains("10:00–11:00") && clash.contains("same staff member"))
        assertNull(vm.state.value.savedId)
        assertEquals(1, f.env.appointmentDao.rows.size)
    }

    @Test
    fun inlineError_endBeforeStart() {
        f.env.loginAs(Role.RECEPTIONIST)
        val vm = form()
        vm.onChange(AppointmentField.DATE, "03/12/2026")
        vm.onChange(AppointmentField.START, "11:00")
        vm.onChange(AppointmentField.END, "10:00")
        assertEquals("End time must be after the start time", vm.state.value.visibleError(AppointmentField.END))
    }

    @Test
    fun staffNotOnCareTeam_showsInlineErrorUnderStaff_andNothingSaved() = runBlocking<Unit> {
        f.env.loginAs(Role.RECEPTIONIST)
        val vm = form()
        vm.onChange(AppointmentField.PATIENT, f.onTeam)
        vm.onChange(AppointmentField.STAFF, "nurse-2") // on offTeam's team, not onTeam's
        vm.onChange(AppointmentField.DATE, "03/12/2026")
        vm.onChange(AppointmentField.START, "10:00")
        vm.onChange(AppointmentField.END, "11:00")
        vm.onChange(AppointmentField.TYPE, "HOME_VISIT")
        vm.onChange(AppointmentField.LOCATION, "Patient's home")
        vm.save()
        assertEquals(AppointmentRules.NOT_ON_CARE_TEAM, vm.state.value.visibleError(AppointmentField.STAFF))
        assertNull(vm.state.value.savedId)
        assertTrue(f.env.appointmentDao.rows.isEmpty())
    }
}
