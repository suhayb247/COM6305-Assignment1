package com.eastwest.hospicecare

import android.content.Context
import android.os.SystemClock
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.AppDatabase
import com.eastwest.hospicecare.data.AppointmentRepository
import com.eastwest.hospicecare.data.AuditRepository
import com.eastwest.hospicecare.data.CareRecordRepository
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.StaffRepository
import com.eastwest.hospicecare.data.VisitRepository
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.security.PasswordHasher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Clock

/**
 * Manual dependency injection (05-architecture: Hilt rejected for project size).
 *
 * This one object builds every long-lived service once and hands the same
 * instance to whoever needs it. There is no framework or generated code: you can
 * read top to bottom exactly what depends on what. ViewModels get their
 * dependencies from here through a factory (see ui/navigation/AppNavHost.kt).
 *
 * `by lazy` builds each object on first use, so app start-up does not open the
 * database or load the password blocklist until a screen needs them.
 */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    // The system clock, in the device's time zone, so "today" for date checks is
    // the local date. Tests pass a fixed clock instead.
    val clock: Clock = Clock.systemDefaultZone()

    private val database: AppDatabase by lazy { AppDatabase.build(appContext) }

    /**
     * Work that must outlive any one screen: the inactivity watcher and the audit
     * rows written as a session ends. SupervisorJob: one failed job does not
     * cancel the others. Main.immediate: the watcher reads state that taps write
     * on the main thread; the database calls move off it by themselves (Room).
     */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // The append-only audit trail (US-18). Everything that changes data, and every denial, writes here.
    val auditLogger: AuditLogger by lazy { AuditLogger(database.auditLogDao(), clock) }

    // In memory only (US-07). elapsedRealtime: counts during sleep, and the user cannot change it.
    val sessionManager = SessionManager(
        audit = auditLogger,
        scope = appScope,
        now = SystemClock::elapsedRealtime,
    )

    init {
        // One watcher for the life of the process: ends a session after 5 idle minutes (SR-04).
        appScope.launch { sessionManager.watchInactivity() }
    }

    val passwordPolicy: PasswordPolicy by lazy { PasswordPolicy() }

    // One hasher for login and account creation.
    private val passwordHasher: PasswordHasher by lazy { PasswordHasher() }

    val authService: AuthService by lazy {
        AuthService(
            staffDao = database.staffDao(),
            hasher = passwordHasher,
            policy = passwordPolicy, // one shared copy of the blocklist
            clock = clock,
            audit = auditLogger,
        )
    }

    // The RBAC matrix. It asks the care_team table whether a user is on a patient's team,
    // and reports every denial to the audit trail.
    val policyCheck: PolicyCheck by lazy {
        val careTeamDao = database.careTeamDao()
        PolicyCheck(
            isOnCareTeam = { patientId, staffId -> careTeamDao.isMember(patientId, staffId) },
            onDenied = { actorId, permission, patientId -> auditLogger.denied(actorId, permission, patientId) },
        )
    }

    val patientRepository: PatientRepository by lazy {
        PatientRepository(
            patientDao = database.patientDao(),
            nextOfKinDao = database.nextOfKinDao(),
            careTeamDao = database.careTeamDao(),
            staffDao = database.staffDao(),
            policy = policyCheck,
            sessionManager = sessionManager,
            clock = clock,
            auditLogger = auditLogger,
        )
    }

    val staffRepository: StaffRepository by lazy {
        StaffRepository(
            staffDao = database.staffDao(),
            hasher = passwordHasher,
            passwordPolicy = passwordPolicy,
            policy = policyCheck,
            sessionManager = sessionManager,
            clock = clock,
            auditLogger = auditLogger,
        )
    }

    val appointmentRepository: AppointmentRepository by lazy {
        AppointmentRepository(
            appointmentDao = database.appointmentDao(),
            visitDao = database.visitDao(),
            patientDao = database.patientDao(),
            staffDao = database.staffDao(),
            careTeamDao = database.careTeamDao(), // booked staff must be on the patient's care team
            policy = policyCheck,
            sessionManager = sessionManager,
            clock = clock,
            auditLogger = auditLogger,
        )
    }

    // Reading the audit trail: Administrator only (AUDIT_READ).
    val auditRepository: AuditRepository by lazy {
        AuditRepository(database.auditLogDao(), policyCheck, sessionManager)
    }

    // Care records and the care plan (US-14 to US-16). Insert-only: amendments add versions.
    val careRecordRepository: CareRecordRepository by lazy {
        CareRecordRepository(
            dao = database.careRecordDao(),
            policy = policyCheck,
            sessionManager = sessionManager,
            clock = clock,
            auditLogger = auditLogger,
        )
    }

    val visitRepository: VisitRepository by lazy {
        VisitRepository(
            visitDao = database.visitDao(),
            appointmentDao = database.appointmentDao(),
            policy = policyCheck,
            sessionManager = sessionManager,
            clock = clock,
            auditLogger = auditLogger,
        )
    }
}
