package com.eastwest.hospicecare.security

import com.eastwest.hospicecare.audit.AuditLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Runs the integrity checks once per app process and remembers the result (SR-16).
 *
 * - [decision] is null until the checks have run, then Trusted or Warn. The login
 *   screen shows its warning banner from it.
 * - A Warn writes ONE INTEGRITY_WARNING audit row per app start, so the
 *   administrator sees it in the audit viewer without the log filling up on every
 *   screen rotation.
 * - Nothing here can stop anyone logging in: see the decision in IntegrityChecker.kt.
 *
 * @param check the checks to run; IntegrityChecker::check in the app, a fixed set in tests.
 * @param audit a function, like SessionManager's, because the audit logger needs the
 *   database, which is only open after AppContainer is built.
 */
class IntegrityMonitor(
    private val check: () -> Set<IntegrityIssue>,
    private val audit: () -> AuditLogger,
) {
    private val _decision = MutableStateFlow<IntegrityDecision?>(null)
    val decision: StateFlow<IntegrityDecision?> = _decision.asStateFlow()

    private val mutex = Mutex()

    /** Safe to call more than once: only the first call checks and audits. */
    suspend fun runOnce() = mutex.withLock {
        if (_decision.value != null) return@withLock
        val decision = IntegrityDecision.from(check())
        // Publish first, so the warning shows even if the audit write were to fail.
        _decision.value = decision
        if (decision is IntegrityDecision.Warn) audit().integrityWarning(decision.issues)
    }
}
