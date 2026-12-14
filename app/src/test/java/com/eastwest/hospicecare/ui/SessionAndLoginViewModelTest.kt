package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.BootstrapResult
import com.eastwest.hospicecare.domain.FakeStaffDao
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.domain.Session
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.security.PasswordHasher
import com.eastwest.hospicecare.ui.login.LoginViewModel
import com.eastwest.hospicecare.ui.patients.PatientListViewModel
import com.eastwest.hospicecare.ui.setup.FirstRunSetupViewModel
import com.eastwest.hospicecare.ui.setup.SetupField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import com.eastwest.hospicecare.domain.testSessionManager
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.audit.FakeAuditLogDao

/** US-01, US-02 (UI side), first-run setup, and logout clearing the session. */
class SessionAndLoginViewModelTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val password = "violet harbour lantern 42"
    private val clock = MutableClock()
    private lateinit var staffDao: FakeStaffDao
    private lateinit var auth: AuthService
    private lateinit var session: SessionManager

    @Before
    fun setUp() {
        staffDao = FakeStaffDao()
        auth = AuthService(staffDao, PasswordHasher(iterations = 1_000), PasswordPolicy(), clock, AuditLogger(FakeAuditLogDao(), clock))
        session = testSessionManager()
        runBlocking {
            val r = auth.createInitialAdmin("admin.test", "admin@example.org", "Test Admin", password.toCharArray())
            assertTrue(r is BootstrapResult.Created)
        }
    }

    // The test dispatcher stands in for the CPU pool, so login completes immediately.
    private fun loginVm() = LoginViewModel(auth, session, clock, mainRule.dispatcher)

    private fun LoginViewModel.attempt(user: String, pass: String) {
        onUsernameChange(user)
        onPasswordChange(pass)
        login()
    }

    @Test
    fun successfulLogin_startsSessionWithRoleAndClearsTheForm() {
        val vm = loginVm()
        vm.attempt("admin.test", password)

        assertTrue(vm.state.value.loggedIn)
        assertEquals("", vm.state.value.password)
        val current = assertNotNullSession()
        assertEquals(Role.ADMIN, current.role)
        assertEquals("Test Admin", current.displayName)
    }

    @Test
    fun wrongPasswordAndUnknownUser_showTheSameGenericMessage() {
        val vm = loginVm()
        vm.attempt("admin.test", "not the password")
        val wrongPassword = vm.state.value.error
        vm.attempt("nobody.here", "not the password")
        val unknownUser = vm.state.value.error

        assertEquals(LoginViewModel.INVALID_CREDENTIALS, wrongPassword)
        assertEquals(wrongPassword, unknownUser)
        assertNull(session.current.value)
        assertEquals("", vm.state.value.password) // password field cleared after a failure
    }

    @Test
    fun lockout_showsRemainingTime() {
        val vm = loginVm()
        repeat(5) { vm.attempt("admin.test", "not the password") }
        assertEquals(
            "Too many failed attempts. This account is locked. Try again in 15 minutes.",
            vm.state.value.error,
        )
        clock.advanceMinutes(14)
        vm.attempt("admin.test", password) // correct password, still locked
        assertEquals(
            "Too many failed attempts. This account is locked. Try again in 1 minute.",
            vm.state.value.error,
        )
        assertNull(session.current.value)
    }

    @Test
    fun loginButtonDisabledUntilBothFieldsFilled() {
        val vm = loginVm()
        assertFalse(vm.state.value.canSubmit)
        vm.onUsernameChange("admin.test")
        assertFalse(vm.state.value.canSubmit)
        vm.onPasswordChange("x")
        assertTrue(vm.state.value.canSubmit)
    }

    @Test
    fun logout_clearsTheSession() {
        loginVm().attempt("admin.test", password)
        assertNotNullSession()

        val env = PatientTestEnv(clock)
        PatientListViewModel(env.repository, session, env.policy).logout()

        // Navigation watches this value: null clears the back stack and shows Login.
        assertNull(session.current.value)
    }

    @Test
    fun logout_isAuditedOnce() {
        val auditDao = FakeAuditLogDao()
        val sm = testSessionManager(AuditLogger(auditDao, clock))
        sm.start(staffDao.rows.values.single())
        val env = PatientTestEnv(clock)
        PatientListViewModel(env.repository, sm, env.policy).logout()
        assertNull(sm.current.value)
        assertEquals("LOGOUT", auditDao.rows.single().action)
    }

    // ---- US-07: the Login screen after a timeout ------------------------------

    @Test
    fun afterTimeout_loginShowsNeutralNotice_once() {
        var now = 0L
        val sm = SessionManager({ AuditLogger(FakeAuditLogDao(), clock) }, CoroutineScope(mainRule.dispatcher), { now })
        sm.start(staffDao.rows.values.single())
        now = SessionManager.TIMEOUT_MILLIS
        assertTrue(sm.expireIfIdle())

        val first = LoginViewModel(auth, sm, clock, mainRule.dispatcher)
        assertEquals("Session timed out. Please log in again.", first.state.value.notice)
        assertFalse("names nobody", first.state.value.notice!!.contains("Test Admin"))
        assertNull(first.state.value.error)
        assertNull("a later Login screen does not repeat it", LoginViewModel(auth, sm, clock, mainRule.dispatcher).state.value.notice)
    }

    @Test
    fun afterLogout_loginShowsNoNotice() {
        loginVm().attempt("admin.test", password)
        session.logout()
        assertNull(loginVm().state.value.notice)
    }

    // ---- First-run setup ----------------------------------------------------

    @Test
    fun setup_showsPolicyErrorsAndRefusesOnceStaffExist() {
        val vm = FirstRunSetupViewModel(auth, PasswordPolicy(), mainRule.dispatcher)
        vm.onChange(SetupField.PASSWORD, "password1234567") // blocklisted
        assertEquals(
            "This password is too common. Choose a different one",
            vm.state.value.visibleError(SetupField.PASSWORD),
        )

        vm.onChange(SetupField.USERNAME, "second.admin")
        vm.onChange(SetupField.DISPLAY_NAME, "Second Admin")
        vm.onChange(SetupField.EMAIL, "second@example.org")
        vm.onChange(SetupField.PASSWORD, "another long passphrase")
        vm.onChange(SetupField.CONFIRM_PASSWORD, "another long passphrase")
        assertTrue(vm.state.value.canSubmit)
        vm.submit()

        // An admin already exists (setUp), so no second account is created.
        assertEquals(1, staffDao.rows.size)
        assertTrue(vm.state.value.completed) // the app moves on to Login
        assertEquals("", vm.state.value.value(SetupField.PASSWORD)) // password removed from UI state
    }

    @Test
    fun setup_onAFreshInstall_createsTheAdministrator() {
        val freshDao = FakeStaffDao()
        val freshAuth = AuthService(freshDao, PasswordHasher(iterations = 1_000), PasswordPolicy(), clock, AuditLogger(FakeAuditLogDao(), clock))
        val vm = FirstRunSetupViewModel(freshAuth, PasswordPolicy(), mainRule.dispatcher)
        mapOf(
            SetupField.USERNAME to "a.admin",
            SetupField.DISPLAY_NAME to "Alex Example",
            SetupField.EMAIL to "alex@example.org",
            SetupField.PASSWORD to "purple tractor sings loudly",
            SetupField.CONFIRM_PASSWORD to "purple tractor sings",
        ).forEach { (f, v) -> vm.onChange(f, v) }
        assertEquals("Passwords do not match", vm.state.value.visibleError(SetupField.CONFIRM_PASSWORD))
        assertFalse(vm.state.value.canSubmit)

        vm.onChange(SetupField.CONFIRM_PASSWORD, "purple tractor sings loudly")
        vm.submit()
        assertTrue(vm.state.value.completed)
        assertEquals(Role.ADMIN, freshDao.rows.values.single().role)
    }

    private fun assertNotNullSession(): Session = requireNotNull(session.current.value) { "expected a session" }
}
