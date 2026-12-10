package com.eastwest.hospicecare.data

import android.database.sqlite.SQLiteConstraintException
import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.dao.StaffDao
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.data.entity.StaffSummary
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.ValidationResult
import com.eastwest.hospicecare.domain.Validators
import com.eastwest.hospicecare.domain.orThrow
import com.eastwest.hospicecare.security.PasswordHasher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.time.Clock
import java.util.UUID

/** Outcome of creating a staff account (US-08). */
sealed interface CreateStaffResult {
    data class Created(val staffId: String) : CreateStaffResult
    data object DuplicateUsername : CreateStaffResult
    data object DuplicateEmail : CreateStaffResult
    data class Rejected(val message: String) : CreateStaffResult
}

/** Outcome of disabling or enabling an account (US-09). */
sealed interface StatusChangeResult {
    data object Done : StatusChangeResult
    /** An Admin may not disable their own account, so the last Admin can never lock everyone out. */
    data object CannotDisableSelf : StatusChangeResult
    data object NotFound : StatusChangeResult
}

/**
 * Staff account management, Administrator only (US-08, US-09, FR-02).
 *
 * Every function first checks STAFF_MANAGE with PolicyCheck, so the rule holds
 * even if a non-admin reached the screen or called this class directly.
 *
 * There is no delete function: a leaver is DISABLED, never removed, so the audit
 * trail always points at a real account (US-09).
 *
 * Nothing here logs. Usernames, emails and passwords never reach Logcat (SR-10).
 * The audit trail (US-18) gets the account's ID only, never its username or email.
 */
class StaffRepository(
    private val staffDao: StaffDao,
    private val hasher: PasswordHasher,
    private val passwordPolicy: PasswordPolicy,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    private val clock: Clock,
    private val auditLogger: AuditLogger,
) {

    private suspend fun requireStaffManage() =
        policy.require(sessionManager.current.value, Permission.STAFF_MANAGE).orThrow()

    /** All accounts, without password fields. */
    fun observeAll(): Flow<List<StaffSummary>> = flow {
        requireStaffManage()
        emitAll(staffDao.observeSummaries())
    }

    /**
     * Creates an ACTIVE account with the initial [password] chosen by the Admin.
     * The same rules as first-run setup: valid username, email and name, and the
     * SR-02 password policy. [password] is wiped before this returns.
     *
     * Usernames are unique ignoring case (US-08): the NOCASE column makes
     * findByUsername("J.Smith") find "j.smith". The unique index is the backstop.
     */
    suspend fun create(
        username: String,
        email: String,
        displayName: String,
        role: Role,
        password: CharArray,
    ): CreateStaffResult {
        try {
            requireStaffManage()
            val cleanUsername = username.trim()
            val cleanEmail = email.trim()
            val cleanName = displayName.trim()

            listOf(
                Validators.validateUsername(cleanUsername),
                Validators.validateEmail(cleanEmail),
                Validators.validateName(cleanName),
                passwordPolicy.check(password),
            ).firstOrNull { !it.isValid }?.let {
                return CreateStaffResult.Rejected((it as ValidationResult.Invalid).message)
            }
            if (staffDao.findByUsername(cleanUsername) != null) return CreateStaffResult.DuplicateUsername
            if (staffDao.findByEmail(cleanEmail) != null) return CreateStaffResult.DuplicateEmail

            val hashed = hasher.hash(password) // also wipes password
            val now = clock.millis()
            val staff = Staff(
                id = UUID.randomUUID().toString(),
                username = cleanUsername,
                email = cleanEmail,
                displayName = cleanName,
                role = role,
                status = StaffStatus.ACTIVE,
                passwordHash = hashed.hash,
                salt = hashed.salt,
                createdAt = now, // US-08: created/updated timestamps recorded
                updatedAt = now,
            )
            return try {
                staffDao.insert(staff)
                audit(AuditAction.STAFF_CREATE, staff.id)
                CreateStaffResult.Created(staff.id)
            } catch (e: SQLiteConstraintException) {
                // Two saves at the same moment: the unique index refused the second.
                CreateStaffResult.DuplicateUsername
            }
        } finally {
            password.fill('\u0000')
        }
    }

    /**
     * Disables ([disabled] = true) or re-enables an account (US-09).
     * A disabled user cannot log in (AuthService checks status). Re-enabling only
     * undoes a DISABLE; a LOCKED account still waits out its 15-minute lock.
     */
    suspend fun setDisabled(staffId: String, disabled: Boolean): StatusChangeResult {
        requireStaffManage()
        if (disabled && staffId == sessionManager.current.value?.staffId) {
            return StatusChangeResult.CannotDisableSelf
        }
        val staff = staffDao.findById(staffId) ?: return StatusChangeResult.NotFound
        val newStatus = when {
            disabled -> StaffStatus.DISABLED
            staff.status == StaffStatus.DISABLED -> StaffStatus.ACTIVE
            else -> return StatusChangeResult.Done // already enabled; nothing to change
        }
        staffDao.update(staff.copy(status = newStatus, updatedAt = clock.millis()))
        audit(if (disabled) AuditAction.STAFF_DISABLE else AuditAction.STAFF_ENABLE, staffId)
        return StatusChangeResult.Done
    }

    /** One SUCCESS row: the logged-in Admin acted on account [staffId]. */
    private suspend fun audit(action: AuditAction, staffId: String) = auditLogger.record(
        sessionManager.current.value?.staffId, action, entityType = AuditEntityType.STAFF, entityId = staffId,
    )
}
