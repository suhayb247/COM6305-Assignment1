package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.dao.StaffDao
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.security.PasswordHasher
import java.time.Clock
import java.util.UUID

/** Outcome of a login attempt (US-01, US-02). */
sealed interface LoginResult {
    data class Success(val staff: Staff) : LoginResult

    /** Used for an unknown username AND a wrong password, so the two look identical. */
    data object InvalidCredentials : LoginResult

    /** [until] is epoch millis, so the UI can say when to try again. */
    data class Locked(val until: Long) : LoginResult

    data object Disabled : LoginResult
}

/** Outcome of the first-run admin setup. */
sealed interface BootstrapResult {
    data class Created(val staff: Staff) : BootstrapResult

    /** Staff already exist, so bootstrap is permanently switched off. */
    data object AlreadyInitialised : BootstrapResult

    data class Rejected(val message: String) : BootstrapResult
}

/**
 * Login and first-run setup (US-01, US-02; SR-01, SR-02, SR-03).
 *
 * Everything here is in the domain layer, so the rules hold no matter which
 * screen (or test) calls it. Nothing in this class logs: usernames, passwords,
 * hashes and salts must never reach Logcat (SR-10).
 *
 * @param clock injected instead of calling System.currentTimeMillis(), so tests
 *   can move time forward 15 minutes without waiting.
 * @param audit every login attempt writes exactly one audit row (US-18, US-02).
 *   Who is the ACTOR depends on whether the password was proven:
 *    - correct password (SUCCESS, or DENIED because disabled): the account holder.
 *    - wrong password, unknown user, or locked (password not checked): null,
 *      because nothing proves who was typing. The targeted account, if it
 *      exists, is the entity instead.
 *   The typed username is never stored: people sometimes type their password
 *   into the username box.
 */
class AuthService(
    private val staffDao: StaffDao,
    private val hasher: PasswordHasher,
    private val policy: PasswordPolicy,
    private val clock: Clock,
    private val audit: AuditLogger,
) {

    /**
     * A hash of a random password nobody knows. When the username does not exist,
     * we still verify against this, so an unknown user costs the same PBKDF2 time
     * as a wrong password. Otherwise an attacker could tell "no such user"
     * (instant) from "wrong password" (slow) by timing the reply.
     * `lazy` creates it on first use, so building the service stays cheap.
     */
    private val dummyHash by lazy { hasher.hash(UUID.randomUUID().toString().toCharArray()) }

    /**
     * Checks [password] for [username]. [password] is wiped before this returns.
     *
     * Order of checks, and why:
     *  1. Unknown user -> spend the same hashing time, return InvalidCredentials.
     *  2. Lock still active -> Locked, WITHOUT checking the password. If we checked
     *     it, an attacker could keep guessing during the lock and the reply would
     *     tell them when a guess was right, which defeats the lockout.
     *  3. Wrong password -> count the failure; the 5th failure in a row locks.
     *  4. Right password but DISABLED -> Disabled. This only comes after the
     *     password check, so someone without the password cannot discover that an
     *     account was disabled.
     *  5. Success -> reset the counter, record lastLoginAt.
     */
    suspend fun login(username: String, password: CharArray): LoginResult {
        try {
            val now = clock.millis()
            val staff = staffDao.findByUsername(username.trim())

            if (staff == null) {
                hasher.verify(password, dummyHash.hash, dummyHash.salt) // result ignored on purpose
                // Also written for an unknown user, so it costs the same time as a known one.
                audit.record(null, AuditAction.LOGIN, AuditOutcome.FAILED)
                return LoginResult.InvalidCredentials
            }

            val lockedUntil = staff.lockedUntil
            if (lockedUntil != null && now < lockedUntil) {
                auditLogin(null, AuditAction.LOGIN, AuditOutcome.DENIED, staff.id)
                return LoginResult.Locked(lockedUntil)
            }

            // A lock that has expired is cleared, giving the user 5 fresh attempts.
            val current = if (lockedUntil != null) clearExpiredLock(staff, now) else staff

            if (!hasher.verify(password, current.passwordHash, current.salt)) {
                return recordFailure(current, now)
            }

            if (current.status == StaffStatus.DISABLED) {
                auditLogin(current.id, AuditAction.LOGIN, AuditOutcome.DENIED, current.id)
                return LoginResult.Disabled
            }

            val loggedIn = current.copy(
                failedAttempts = 0,
                lastLoginAt = now,
                updatedAt = now,
            )
            staffDao.update(loggedIn)
            auditLogin(loggedIn.id, AuditAction.LOGIN, AuditOutcome.SUCCESS, loggedIn.id)
            return LoginResult.Success(loggedIn)
        } finally {
            password.fill('\u0000') // also covers the early returns above
        }
    }

    private suspend fun clearExpiredLock(staff: Staff, now: Long): Staff {
        val cleared = staff.copy(
            // Only undo a lock. A DISABLED account stays disabled.
            status = if (staff.status == StaffStatus.LOCKED) StaffStatus.ACTIVE else staff.status,
            failedAttempts = 0,
            lockedUntil = null,
            updatedAt = now,
        )
        staffDao.update(cleared)
        return cleared
    }

    private suspend fun recordFailure(staff: Staff, now: Long): LoginResult {
        val attempts = staff.failedAttempts + 1
        if (attempts >= MAX_FAILED_ATTEMPTS) {
            val until = now + LOCK_DURATION_MILLIS
            staffDao.update(
                staff.copy(
                    status = if (staff.status == StaffStatus.DISABLED) staff.status else StaffStatus.LOCKED,
                    failedAttempts = attempts,
                    lockedUntil = until,
                    updatedAt = now,
                ),
            )
            // US-02: "the event is audited". One LOGIN_LOCKOUT row replaces this attempt's LOGIN row.
            auditLogin(null, AuditAction.LOGIN_LOCKOUT, AuditOutcome.FAILED, staff.id)
            return LoginResult.Locked(until)
        }
        staffDao.update(staff.copy(failedAttempts = attempts, updatedAt = now))
        auditLogin(null, AuditAction.LOGIN, AuditOutcome.FAILED, staff.id)
        return LoginResult.InvalidCredentials
    }

    /** [accountId] is the account the attempt was made against; [actorId] see the class comment. */
    private suspend fun auditLogin(actorId: String?, action: AuditAction, outcome: AuditOutcome, accountId: String) =
        audit.record(actorId, action, outcome, AuditEntityType.STAFF, accountId)

    /**
     * True on a fresh install (no staff yet), when the app must show first-run
     * setup instead of the login screen.
     */
    suspend fun isFirstRun(): Boolean = staffDao.count() == 0

    /**
     * Creates the first Administrator on a fresh install. It works only while the
     * staff table is empty; after that, accounts are created by an admin (US-08).
     * The password is typed by the person installing the app, so there is no
     * default or hard-coded admin password anywhere in the source or BuildConfig,
     * which a reverse engineer could otherwise find (MUC-06). [password] is wiped
     * before this returns.
     */
    suspend fun createInitialAdmin(
        username: String,
        email: String,
        displayName: String,
        password: CharArray,
    ): BootstrapResult {
        try {
            if (staffDao.count() > 0) return BootstrapResult.AlreadyInitialised

            val cleanUsername = username.trim()
            if (cleanUsername.isEmpty()) return BootstrapResult.Rejected("Username is required")

            listOf(
                Validators.validateEmail(email.trim()),
                Validators.validateName(displayName.trim()),
                policy.check(password),
            ).firstOrNull { !it.isValid }?.let {
                return BootstrapResult.Rejected((it as ValidationResult.Invalid).message)
            }

            val hashed = hasher.hash(password) // also wipes password
            val now = clock.millis()
            val admin = Staff(
                id = UUID.randomUUID().toString(),
                username = cleanUsername,
                email = email.trim(),
                displayName = displayName.trim(),
                role = Role.ADMIN,
                status = StaffStatus.ACTIVE,
                passwordHash = hashed.hash,
                salt = hashed.salt,
                createdAt = now,
                updatedAt = now,
            )
            staffDao.insert(admin)
            // The first account creates itself, so it is both the actor and the entity.
            audit.record(admin.id, AuditAction.STAFF_CREATE, AuditOutcome.SUCCESS, AuditEntityType.STAFF, admin.id)
            return BootstrapResult.Created(admin)
        } finally {
            password.fill('\u0000')
        }
    }

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCK_DURATION_MILLIS = 15 * 60 * 1000L // 15 minutes (SR-03)
    }
}
