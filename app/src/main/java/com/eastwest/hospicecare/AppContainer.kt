package com.eastwest.hospicecare

import android.content.Context
import android.os.SystemClock
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.AppDatabase
import com.eastwest.hospicecare.data.AppointmentRepository
import com.eastwest.hospicecare.data.AuditRepository
import com.eastwest.hospicecare.data.EncryptedDatabaseOpener
import com.eastwest.hospicecare.data.CareRecordRepository
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.StaffRepository
import com.eastwest.hospicecare.data.VisitRepository
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.security.AndroidDeviceSignals
import com.eastwest.hospicecare.security.AndroidKeystoreKeyProvider
import com.eastwest.hospicecare.security.DatabaseKeyException
import com.eastwest.hospicecare.security.IntegrityChecker
import com.eastwest.hospicecare.security.IntegrityMonitor
import com.eastwest.hospicecare.security.KeyManager
import com.eastwest.hospicecare.security.PasswordHasher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Clock

/**
 * Manual dependency injection (05-architecture: Hilt rejected for project size).
 *
 * This one object builds every long-lived service once and hands the same
 * instance to whoever needs it. There is no framework or generated code: you can
 * read top to bottom exactly what depends on what. ViewModels get their
 * dependencies from here through a factory (see ui/navigation/AppNavHost.kt).
 *
 * `by lazy` builds each object on first use. The database is the exception: it
 * must be opened with [openDatabase] (MainActivity does this) before any repository is used.
 */
/** Outcome of [AppContainer.openDatabase]. */
sealed interface DatabaseOpenResult {
    data object Ready : DatabaseOpenResult

    /** [reason] null: an unexpected error not related to the key. */
    data class Failed(val reason: DatabaseKeyException.Reason?) : DatabaseOpenResult
}

class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    // The system clock, in the device's time zone, so "today" for date checks is
    // the local date. Tests pass a fixed clock instead.
    val clock: Clock = Clock.systemDefaultZone()

    /**
     * The database key (US-17). The wrapped passphrase lives in noBackupFilesDir:
     * app-private, and excluded from backups and device transfer by Android itself.
     */
    private val keyManager: KeyManager by lazy {
        KeyManager(
            keyProvider = AndroidKeystoreKeyProvider(),
            wrappedFile = File(appContext.noBackupFilesDir, KeyManager.WRAPPED_FILE_NAME),
        )
    }

    // Set once by openDatabase(). @Volatile: written on an IO thread, read on the main thread.
    @Volatile
    private var openedDatabase: AppDatabase? = null
    private val openMutex = Mutex()

    // Repositories are only built after MainActivity has a Ready result, so this never throws in use.
    private val database: AppDatabase
        get() = checkNotNull(openedDatabase) { "Database not open: call openDatabase() first" }

    /** Ready if the database is already open (e.g. after a screen rotation), else null. */
    fun databaseStateNow(): DatabaseOpenResult? = if (openedDatabase != null) DatabaseOpenResult.Ready else null

    /**
     * Unwraps the key, upgrades a plaintext database if there is one, and opens the
     * encrypted database. Off the main thread: key derivation and the one-off upgrade
     * take noticeable time. The mutex makes a second caller wait for the first
     * instead of opening the file twice. A failure is not cached, so reopening the
     * app tries again.
     */
    suspend fun openDatabase(): DatabaseOpenResult = openMutex.withLock {
        if (openedDatabase != null) return@withLock DatabaseOpenResult.Ready
        withContext(Dispatchers.IO) {
            try {
                openedDatabase = EncryptedDatabaseOpener(appContext, keyManager).open()
                // SR-16: now that the audit trail can be written, check the device once.
                // In the background, so the login screen is not held up by it.
                appScope.launch(Dispatchers.IO) {
                    try {
                        integrityMonitor.runOnce()
                    } catch (e: Exception) {
                        // A failed audit write must not crash the app; the banner still
                        // shows, because runOnce publishes the result first. Not logged (SR-10).
                    }
                }
                DatabaseOpenResult.Ready
            } catch (e: DatabaseKeyException) {
                DatabaseOpenResult.Failed(e.reason)
            } catch (e: Exception) {
                // Not logged: an exception message could contain data (SR-10).
                DatabaseOpenResult.Failed(null)
            }
        }
    }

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
    // Built now, before the database is open (MainActivity uses it from onStart), so it gets
    // the audit logger through a function: `auditLogger` reads the database, and reading it
    // here would throw "Database not open" and crash the app in Application.onCreate.
    val sessionManager = SessionManager(
        audit = { auditLogger },
        scope = appScope,
        now = SystemClock::elapsedRealtime,
    )

    init {
        // One watcher for the life of the process: ends a session after 5 idle minutes (SR-04).
        appScope.launch { sessionManager.watchInactivity() }
    }

    /**
     * Root, debugger, emulator and signature checks (SR-16). isReleaseBuild is
     * !BuildConfig.DEBUG, so it is true for release and releaseSmoke builds.
     * Built now (cheap: nothing runs until runOnce), with the audit logger passed as
     * a function for the same reason as sessionManager above.
     */
    val integrityMonitor = IntegrityMonitor(
        check = IntegrityChecker(
            signals = AndroidDeviceSignals(appContext),
            isReleaseBuild = !BuildConfig.DEBUG,
            expectedCertSha256 = BuildConfig.EXPECTED_CERT_SHA256,
        )::check,
        audit = { auditLogger },
    )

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
