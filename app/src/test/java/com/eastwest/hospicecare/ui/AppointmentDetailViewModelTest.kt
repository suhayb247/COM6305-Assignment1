package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.AppointmentTestFixture
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.ui.appointments.AppointmentDetailViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * The appointment detail screen (US-11, US-13): which of Edit, Cancel and
 * Check in each role sees. Buttons are convenience only; VisitRepositoryTest and
 * AppointmentRepositoryRbacTest prove the real control.
 */
class AppointmentDetailViewModelTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val f = AppointmentTestFixture()

    @Before
    fun setUp() = runBlocking<Unit> { f.setUp() }

    private fun detail(id: String) = AppointmentDetailViewModel(
        f.appointments, f.visits, id, f.env.policy, f.env.sessionManager, f.clock,
    ).also { it.load() }

    @Test
    fun detailButtons_perRole() = runBlocking<Unit> {
        val hcaOwn = f.bookAsReceptionist(f.onTeam, "hca-1", 10, 11)
        val nurses = f.bookAsReceptionist(f.onTeam, "nurse-1", 12, 13)

        f.env.loginAs(Role.RECEPTIONIST)
        detail(hcaOwn).state.value.let {
            assertTrue(it.canCancel); assertTrue(it.canEdit); assertFalse(it.canCheckIn)
        }

        f.env.loginAs(Role.ADMIN)
        detail(hcaOwn).state.value.let {
            assertFalse(it.canCancel); assertFalse(it.canEdit); assertFalse(it.canCheckIn)
        }

        f.env.loginAs(Role.HCA, "hca-1")
        detail(hcaOwn).state.value.let {
            assertTrue(it.canCheckIn); assertFalse(it.canEdit); assertFalse(it.canCancel)
        }
        assertTrue(detail(nurses).state.value.accessDenied) // not their own appointment

        f.env.loginAs(Role.NURSE, "nurse-1")
        detail(nurses).state.value.let {
            assertTrue(it.canCheckIn); assertTrue(it.canEdit); assertFalse(it.canCancel)
        }
    }
}
