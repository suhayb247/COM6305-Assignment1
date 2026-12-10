package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.security.PasswordHasher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.audit.FakeAuditLogDao

/** US-01 and US-02 tests. All accounts and passwords are synthetic. */
class AuthServiceTest {

    private val adminPassword = "violet harbour lantern 42"
    private lateinit var dao: FakeStaffDao
    private lateinit var clock: MutableClock
    private lateinit var auth: AuthService

    @Before
    fun setUp() = runBlocking {
        dao = FakeStaffDao()
        clock = MutableClock()
        auth = AuthService(dao, PasswordHasher(iterations = 1_000), PasswordPolicy(), clock, AuditLogger(FakeAuditLogDao(), clock))
        val result = auth.createInitialAdmin("admin.test", "admin@example.org", "Test Admin", adminPassword.toCharArray())
        assertTrue(result is BootstrapResult.Created)
    }

    private fun login(user: String = "admin.test", pass: String = adminPassword) =
        runBlocking { auth.login(user, pass.toCharArray()) }

    private fun admin() = dao.rows.values.single()

    private fun failTimes(n: Int) = repeat(n) { login(pass = "wrong password guess") }

    // ---- US-01: login -------------------------------------------------------

    @Test
    fun correctLogin_succeedsAndRecordsLastLogin() {
        val result = login()
        assertTrue(result is LoginResult.Success)
        assertEquals(Role.ADMIN, (result as LoginResult.Success).staff.role)
        assertEquals(clock.millis(), admin().lastLoginAt)
    }

    @Test
    fun usernameIsCaseInsensitiveAndTrimmed() {
        assertTrue(login(user = "  ADMIN.Test ") is LoginResult.Success)
    }

    @Test
    fun wrongPassword_isInvalidCredentials() {
        assertEquals(LoginResult.InvalidCredentials, login(pass = "not the password"))
    }

    @Test
    fun unknownUser_getsTheSameResultAsWrongPassword() {
        // Same object, so the UI has nothing to tell the two cases apart (no enumeration).
        assertEquals(login(pass = "not the password"), login(user = "nobody.here"))
    }

    @Test
    fun passwordArrayIsWipedAfterLogin() {
        val input = adminPassword.toCharArray()
        runBlocking { auth.login("admin.test", input) }
        assertTrue(input.all { it == '\u0000' })
    }

    @Test
    fun disabledAccount_withCorrectPassword_isDisabled() {
        dao.rows[admin().id] = admin().copy(status = StaffStatus.DISABLED)
        assertEquals(LoginResult.Disabled, login())
    }

    @Test
    fun disabledAccount_withWrongPassword_doesNotRevealDisabled() {
        dao.rows[admin().id] = admin().copy(status = StaffStatus.DISABLED)
        assertEquals(LoginResult.InvalidCredentials, login(pass = "not the password"))
    }

    // ---- US-02: lockout -----------------------------------------------------

    @Test
    fun fourFailures_doNotLock() {
        failTimes(4)
        assertEquals(4, admin().failedAttempts)
        assertEquals(StaffStatus.ACTIVE, admin().status)
    }

    @Test
    fun fifthFailure_locksFor15Minutes() {
        failTimes(4)
        val result = login(pass = "wrong password guess")
        val expectedUntil = clock.millis() + 15 * 60 * 1000L
        assertEquals(LoginResult.Locked(expectedUntil), result)
        assertEquals(StaffStatus.LOCKED, admin().status)
        assertEquals(expectedUntil, admin().lockedUntil)
    }

    @Test
    fun lockedAccount_rejectsEvenTheCorrectPassword() {
        failTimes(5)
        clock.advanceMinutes(14)
        assertTrue(login() is LoginResult.Locked)
    }

    @Test
    fun lockExpiresAfter15Minutes() {
        failTimes(5)
        clock.advanceMinutes(15)
        assertTrue(login() is LoginResult.Success)
        assertEquals(StaffStatus.ACTIVE, admin().status)
        assertNull(admin().lockedUntil)
    }

    @Test
    fun afterLockExpires_userGetsFiveFreshAttempts() {
        failTimes(5)
        clock.advanceMinutes(15)
        failTimes(4)
        assertEquals(StaffStatus.ACTIVE, admin().status)
        assertTrue(login(pass = "wrong password guess") is LoginResult.Locked)
    }

    @Test
    fun successResetsTheFailureCounter() {
        failTimes(4)
        assertTrue(login() is LoginResult.Success)
        assertEquals(0, admin().failedAttempts)
        failTimes(4) // would have been 8 in a row without the reset
        assertEquals(StaffStatus.ACTIVE, admin().status)
    }

    @Test
    fun disabledAccount_staysDisabledWhenALockExpires() {
        dao.rows[admin().id] = admin().copy(status = StaffStatus.DISABLED)
        failTimes(5)
        clock.advanceMinutes(15)
        assertEquals(LoginResult.Disabled, login())
    }

    // ---- First-run bootstrap ------------------------------------------------

    @Test
    fun bootstrap_isRefusedOnceStaffExist() {
        val second = runBlocking {
            auth.createInitialAdmin("second.admin", "second@example.org", "Second Admin", "another long passphrase".toCharArray())
        }
        assertEquals(BootstrapResult.AlreadyInitialised, second)
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun bootstrap_appliesPasswordPolicy() {
        val fresh = AuthService(FakeStaffDao(), PasswordHasher(iterations = 1_000), PasswordPolicy(), clock, AuditLogger(FakeAuditLogDao(), clock))
        val short = runBlocking { fresh.createInitialAdmin("a.admin", "a@example.org", "A Admin", "tooshort".toCharArray()) }
        val common = runBlocking { fresh.createInitialAdmin("a.admin", "a@example.org", "A Admin", "password1234567".toCharArray()) }
        assertTrue(short is BootstrapResult.Rejected)
        assertTrue(common is BootstrapResult.Rejected)
    }

    @Test
    fun bootstrap_storesOnlyHashAndSalt() {
        val stored = admin()
        assertTrue(stored.passwordHash.isNotEmpty() && stored.salt.isNotEmpty())
        assertTrue(!stored.passwordHash.contains(adminPassword) && !stored.toString().contains(stored.passwordHash))
    }
}
