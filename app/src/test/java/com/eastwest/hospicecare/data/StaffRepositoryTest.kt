package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.BootstrapResult
import com.eastwest.hospicecare.domain.FakeStaffDao
import com.eastwest.hospicecare.domain.LoginResult
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.security.PasswordHasher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import com.eastwest.hospicecare.domain.testSessionManager
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.audit.FakeAuditLogDao

/** US-08 (create) and US-09 (disable). All accounts and passwords are synthetic. */
class StaffRepositoryTest {

    private val password = "violet harbour lantern 42" // passes SR-02, synthetic
    private val dao = FakeStaffDao()
    private val clock = MutableClock()
    private val hasher = PasswordHasher(iterations = 1_000) // fast for tests
    private val sessions = testSessionManager()
    private val auth = AuthService(dao, hasher, PasswordPolicy(), clock, AuditLogger(FakeAuditLogDao(), clock))
    private val repo = StaffRepository(
        dao, hasher, PasswordPolicy(), PolicyCheck(isOnCareTeam = { _, _ -> false }), sessions, clock,
        AuditLogger(FakeAuditLogDao(), clock),
    )
    private lateinit var adminId: String

    @Before
    fun setUp() = runTest {
        val result = auth.createInitialAdmin("admin.test", "admin@example.org", "Test Admin", password.toCharArray())
        val admin = (result as BootstrapResult.Created).staff
        adminId = admin.id
        sessions.start(admin)
    }

    private suspend fun createNurse(username: String = "n.example", email: String = "nurse@example.org") =
        repo.create(username, email, "Nina Example", Role.NURSE, password.toCharArray())

    // ---- US-08 ------------------------------------------------------------------------

    @Test
    fun admin_createsAccount_withRoleAndTimestamps() = runTest {
        val id = (createNurse() as CreateStaffResult.Created).staffId
        val saved = dao.rows.getValue(id)
        assertEquals(Role.NURSE, saved.role)
        assertEquals(StaffStatus.ACTIVE, saved.status)
        assertEquals(clock.millis(), saved.createdAt)
        assertEquals(clock.millis(), saved.updatedAt)
    }

    @Test
    fun duplicateUsername_isRejected_ignoringCase() = runTest {
        createNurse(username = "n.example")
        assertEquals(CreateStaffResult.DuplicateUsername, createNurse(username = "N.Example", email = "other@example.org"))
    }

    @Test
    fun duplicateEmail_isRejected() = runTest {
        createNurse(email = "nurse@example.org")
        assertEquals(CreateStaffResult.DuplicateEmail, createNurse(username = "other.user", email = "NURSE@example.org"))
    }

    @Test
    fun weakPassword_isRejected() = runTest {
        val result = repo.create("n.example", "nurse@example.org", "Nina Example", Role.NURSE, "short".toCharArray())
        assertTrue(result is CreateStaffResult.Rejected)
    }

    @Test
    fun password_isWipedAfterCreate() = runTest {
        val chars = password.toCharArray()
        repo.create("n.example", "nurse@example.org", "Nina Example", Role.NURSE, chars)
        assertTrue(chars.all { it == '\u0000' })
    }

    @Test(expected = AccessDeniedException::class)
    fun nonAdmin_cannotCreateStaff() = runTest {
        val nurseId = (createNurse() as CreateStaffResult.Created).staffId
        sessions.start(dao.rows.getValue(nurseId))
        repo.create("x.user", "x@example.org", "Xavier Example", Role.ADMIN, password.toCharArray())
    }

    @Test(expected = AccessDeniedException::class)
    fun nonAdmin_cannotListStaff() = runTest {
        val nurseId = (createNurse() as CreateStaffResult.Created).staffId
        sessions.start(dao.rows.getValue(nurseId))
        repo.observeAll().first()
    }

    // ---- US-09 ------------------------------------------------------------------------

    @Test
    fun admin_cannotDisableSelf() = runTest {
        assertEquals(StatusChangeResult.CannotDisableSelf, repo.setDisabled(adminId, disabled = true))
        assertEquals(StaffStatus.ACTIVE, dao.rows.getValue(adminId).status)
    }

    @Test
    fun disabledUser_cannotLogIn_andIsNeverDeleted() = runTest {
        val id = (createNurse() as CreateStaffResult.Created).staffId
        assertEquals(LoginResult.Success::class, auth.login("n.example", password.toCharArray())::class)

        assertEquals(StatusChangeResult.Done, repo.setDisabled(id, disabled = true))

        assertEquals(LoginResult.Disabled, auth.login("n.example", password.toCharArray()))
        assertEquals(StaffStatus.DISABLED, dao.rows.getValue(id).status) // still there
    }

    @Test
    fun reEnabledUser_canLogInAgain() = runTest {
        val id = (createNurse() as CreateStaffResult.Created).staffId
        repo.setDisabled(id, disabled = true)
        repo.setDisabled(id, disabled = false)
        assertEquals(LoginResult.Success::class, auth.login("n.example", password.toCharArray())::class)
    }

    @Test
    fun staffList_showsNoPasswordFields_andReflectsDisable() = runTest {
        val id = (createNurse() as CreateStaffResult.Created).staffId
        repo.setDisabled(id, disabled = true)
        val nurse = repo.observeAll().first().single { it.id == id }
        assertEquals(StaffStatus.DISABLED, nurse.status) // StaffSummary has no hash/salt fields at all
    }
}
