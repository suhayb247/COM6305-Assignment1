package com.eastwest.hospicecare.audit

import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.AuditLog
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.BootstrapResult
import com.eastwest.hospicecare.domain.FakeStaffDao
import com.eastwest.hospicecare.domain.LoginResult
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.security.PasswordHasher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * US-01, US-02, US-18: every login attempt writes exactly one audit row with the
 * right outcome. Only a proven password makes the account holder the actor.
 */
class LoginAuditTest {

    private val password = "violet harbour lantern 42" // synthetic
    private val clock = MutableClock()
    private val staffDao = FakeStaffDao()
    private val auditDao = FakeAuditLogDao()
    private val auth = AuthService(staffDao, PasswordHasher(iterations = 1_000), PasswordPolicy(), clock, AuditLogger(auditDao, clock))
    private lateinit var adminId: String

    @Before
    fun setUp() = runBlocking {
        val r = auth.createInitialAdmin("admin.test", "admin@example.org", "Test Admin", password.toCharArray())
        adminId = (r as BootstrapResult.Created).staff.id
    }

    private fun attempt(user: String = "admin.test", pass: String = password): Pair<LoginResult, AuditLog> {
        val before = auditDao.rows.size
        val result = runBlocking { auth.login(user, pass.toCharArray()) }
        val written = auditDao.rows.drop(before)
        assertEquals("exactly one row per attempt", 1, written.size)
        return result to written.single()
    }

    private fun AuditLog.assertIs(action: AuditAction, outcome: AuditOutcome, actor: String?, account: String?) {
        assertEquals(action.name, this.action)
        assertEquals(outcome, this.outcome)
        assertEquals(actor, actorId)
        assertEquals(account, entityId)
        assertEquals(if (account == null) null else AuditEntityType.STAFF, entityType)
    }

    @Test
    fun firstRunSetup_auditsStaffCreate() {
        auditDao.rows.single().assertIs(AuditAction.STAFF_CREATE, AuditOutcome.SUCCESS, adminId, adminId)
    }

    @Test
    fun success() {
        val (result, row) = attempt()
        assertTrue(result is LoginResult.Success)
        row.assertIs(AuditAction.LOGIN, AuditOutcome.SUCCESS, adminId, adminId)
    }

    @Test
    fun wrongPassword_failedWithNoActor() {
        val (result, row) = attempt(pass = "wrong password guess")
        assertEquals(LoginResult.InvalidCredentials, result)
        row.assertIs(AuditAction.LOGIN, AuditOutcome.FAILED, null, adminId)
    }

    @Test
    fun unknownUser_failedWithNoActorOrEntity_andUsernameNotStored() {
        val (_, row) = attempt(user = "nobody.here")
        row.assertIs(AuditAction.LOGIN, AuditOutcome.FAILED, null, null)
        assertTrue(auditDao.rows.none { it.toString().contains("nobody.here") })
    }

    @Test
    fun fifthFailure_writesOneLockoutRow_thenLockedAttemptsAreDenied() {
        repeat(4) { attempt(pass = "wrong password guess").second.assertIs(AuditAction.LOGIN, AuditOutcome.FAILED, null, adminId) }
        val (fifth, lockRow) = attempt(pass = "wrong password guess")
        assertTrue(fifth is LoginResult.Locked)
        lockRow.assertIs(AuditAction.LOGIN_LOCKOUT, AuditOutcome.FAILED, null, adminId)

        // Even the right password is refused during the lock, and that refusal is audited.
        val (locked, deniedRow) = attempt()
        assertTrue(locked is LoginResult.Locked)
        deniedRow.assertIs(AuditAction.LOGIN, AuditOutcome.DENIED, null, adminId)
        assertEquals(1, auditDao.rows.count { it.action == AuditAction.LOGIN_LOCKOUT.name })
    }

    @Test
    fun disabledAccount_correctPassword_deniedWithActor() {
        staffDao.rows[adminId] = staffDao.rows.getValue(adminId).copy(status = StaffStatus.DISABLED)
        val (result, row) = attempt()
        assertEquals(LoginResult.Disabled, result)
        row.assertIs(AuditAction.LOGIN, AuditOutcome.DENIED, adminId, adminId)
    }

    @Test
    fun auditRowsNeverHoldThePassword() {
        attempt(pass = "wrong password guess")
        attempt()
        assertNull(auditDao.rows.firstOrNull { row -> listOf(password, "wrong password guess").any { row.toString().contains(it) } })
    }
}
