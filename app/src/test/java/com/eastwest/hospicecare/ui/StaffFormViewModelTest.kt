package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.StaffRepository
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.BootstrapResult
import com.eastwest.hospicecare.domain.FakeStaffDao
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.security.PasswordHasher
import com.eastwest.hospicecare.ui.staff.StaffField
import com.eastwest.hospicecare.ui.staff.StaffFormViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import com.eastwest.hospicecare.domain.testSessionManager
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.audit.FakeAuditLogDao

/** US-08 form behaviour. Synthetic accounts only. */
class StaffFormViewModelTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val password = "violet harbour lantern 42"
    private val dao = FakeStaffDao()
    private val clock = MutableClock()
    private val hasher = PasswordHasher(iterations = 1_000)
    private val sessions = testSessionManager()
    private val repo = StaffRepository(
        dao, hasher, PasswordPolicy(), PolicyCheck({ _, _ -> false }), sessions, clock, AuditLogger(FakeAuditLogDao(), clock),
    )

    @Before
    fun setUp() = runBlocking {
        val auth = AuthService(dao, hasher, PasswordPolicy(), clock, AuditLogger(FakeAuditLogDao(), clock))
        val result = auth.createInitialAdmin("admin.test", "admin@example.org", "Test Admin", password.toCharArray())
        sessions.start((result as BootstrapResult.Created).staff)
    }

    private fun filledForm(username: String) = StaffFormViewModel(repo, PasswordPolicy(), mainRule.dispatcher).apply {
        onChange(StaffField.USERNAME, username)
        onChange(StaffField.DISPLAY_NAME, "Nina Example")
        onChange(StaffField.EMAIL, "nina@example.org")
        onChange(StaffField.PASSWORD, password)
        onChange(StaffField.CONFIRM_PASSWORD, password)
    }

    @Test
    fun cannotSubmitUntilRoleChosen() {
        val vm = filledForm("n.example")
        assertFalse(vm.state.value.canSubmit)
        vm.onRoleChange(Role.NURSE)
        assertTrue(vm.state.value.canSubmit)
    }

    @Test
    fun duplicateUsername_showsFieldError() {
        val vm = filledForm("ADMIN.TEST").apply { onRoleChange(Role.NURSE) } // same as admin, other case
        vm.submit()
        assertEquals("This username is already in use", vm.state.value.visibleError(StaffField.USERNAME))
        assertFalse(vm.state.value.created)
    }

    @Test
    fun validForm_createsAccount() {
        val vm = filledForm("n.example").apply { onRoleChange(Role.NURSE) }
        vm.submit()
        assertTrue(vm.state.value.created)
        assertEquals(2, dao.rows.size)
    }
}
