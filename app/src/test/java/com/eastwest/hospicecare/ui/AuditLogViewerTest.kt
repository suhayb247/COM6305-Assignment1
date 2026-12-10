package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.data.AuditRepository
import com.eastwest.hospicecare.data.assertDenied
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.ui.audit.AuditLogViewModel
import com.eastwest.hospicecare.ui.patients.PatientListViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * US-18 viewer: Administrator only (checked in AuditRepository, not just hidden),
 * newest first, filter by action and by actor, read-only.
 */
class AuditLogViewerTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val clock = MutableClock()
    private val env = PatientTestEnv(clock)
    private val repo = AuditRepository(env.auditDao, env.policy, env.sessionManager)

    @Before
    fun setUp() = runTest {
        // Three entries a minute apart, by two different users.
        env.audit.record("nurse-1", AuditAction.LOGIN)
        clock.advanceMinutes(1)
        env.audit.record("receptionist", AuditAction.LOGIN)
        clock.advanceMinutes(1)
        env.audit.denied("nurse-1", Permission.PATIENT_READ, "p1")
        env.loginAs(Role.NURSE, "nurse-1")
        env.loginAs(Role.RECEPTIONIST)
    }

    // ---- Repository: the real control --------------------------------------------------

    @Test
    fun admin_readsNewestFirst() = runTest {
        env.loginAs(Role.ADMIN)
        val rows = repo.observe().first()
        assertEquals(listOf(3L, 2L, 1L), rows.map { it.id })
        assertEquals("Test nurse-1", rows.first().actorName)
    }

    @Test
    fun admin_filtersByAction_andByActor() = runTest {
        env.loginAs(Role.ADMIN)
        assertEquals(listOf(2L, 1L), repo.observe(action = "LOGIN").first().map { it.id })
        assertEquals(listOf(3L, 1L), repo.observe(actorId = "nurse-1").first().map { it.id })
        assertEquals(listOf(1L), repo.observe(action = "LOGIN", actorId = "nurse-1").first().map { it.id })
        assertEquals(listOf("LOGIN", "PATIENT_READ"), repo.observeActions().first())
    }

    @Test
    fun everyOtherRole_isRefusedAtRepositoryLevel_andTheAttemptIsAudited() = runTest {
        for (role in Role.entries - Role.ADMIN) {
            env.loginAs(role)
            val before = env.auditDao.rows.size
            assertDenied { repo.observe().first() }
            assertDenied { repo.observeActions().first() }
            assertDenied { repo.observeActors().first() }
            val denials = env.auditDao.rows.drop(before)
            assertEquals(role.name, 3, denials.size)
            assertTrue(denials.all { it.action == Permission.AUDIT_READ.name && it.outcome == AuditOutcome.DENIED })
        }
    }

    @Test
    fun notLoggedIn_isRefused() = runTest {
        env.sessionManager.logout()
        assertDenied { repo.observe().first() }
    }

    // ---- ViewModel and role-aware button --------------------------------------------------

    private fun TestScope.watch(vm: AuditLogViewModel) {
        backgroundScope.launch(mainRule.dispatcher) { vm.items.collect {} }
        backgroundScope.launch(mainRule.dispatcher) { vm.actionChoices.collect {} }
    }

    @Test
    fun viewModel_showsFormattedRows_andFilters() = runTest {
        env.loginAs(Role.ADMIN)
        val vm = AuditLogViewModel(repo, clock)
        watch(vm)
        val newest = vm.items.value.first()
        assertEquals("02/12/2026 09:02:00", newest.time)
        assertEquals("Test nurse-1", newest.actor)
        assertEquals("PATIENT p1", newest.entity)
        assertEquals(AuditOutcome.DENIED, newest.outcome)
        assertEquals(listOf("", "LOGIN", "PATIENT_READ"), vm.actionChoices.value.map { it.id })

        vm.onActionFilter("LOGIN")
        assertEquals(listOf(2L, 1L), vm.items.value.map { it.id })
        vm.onActionFilter(AuditLogViewModel.ANY)
        assertEquals(3, vm.items.value.size)
    }

    @Test
    fun viewModel_nonAdmin_seesNoAccess_andNoRows() = runTest {
        env.loginAs(Role.CLINICIAN)
        val vm = AuditLogViewModel(repo, clock)
        watch(vm)
        assertTrue(vm.accessDenied.value)
        assertTrue(vm.items.value.isEmpty())
    }

    @Test
    fun auditButton_onlyForAdmin() {
        for (role in Role.entries) {
            env.loginAs(role)
            val shown = PatientListViewModel(env.repository, env.sessionManager, env.policy).canReadAudit
            if (role == Role.ADMIN) assertTrue(shown) else assertFalse(role.name, shown)
        }
    }
}
