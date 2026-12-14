package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The logged-in user. Deliberately holds only what screens and (from R2)
 * PolicyCheck need: no password hash, salt or email.
 */
data class Session(val staffId: String, val displayName: String, val role: Role)

/**
 * Who is logged in right now (US-01), and when that ends (US-07, SR-04).
 *
 * Memory only, by design (05-architecture: "no tokens persisted"). Nothing is
 * written to disk, so there is no session file to steal, and when Android kills
 * the app process the session is simply gone: the next start always shows Login.
 * There is no "remember me".
 *
 * A session ends in one of three ways, each audited once (US-18):
 *  - [logout]: the user taps Log out, or closes the app (MainActivity).
 *  - inactivity: 5 minutes with no touch or key press ([expireIfIdle]).
 *  - process death: nothing to do, memory is wiped.
 *
 * Screens observe [current]. When it becomes null, AppNavHost clears the whole back
 * stack and shows Login, so Back cannot return to patient data, and every
 * ViewModel holding patient data is cleared with its screen.
 *
 * How the timeout works: we only REMEMBER the time of the last interaction
 * ([onUserInteraction] is a cheap assignment, called on every tap). One watcher
 * coroutine ([watchInactivity]) sleeps until the deadline, then checks again:
 * if the user touched the screen meanwhile it sleeps for the time left, otherwise
 * it ends the session. There is no timer to cancel and restart on every touch.
 *
 * @param audit gives the logger that records LOGOUT and SESSION_TIMEOUT. A function,
 *   not the logger itself, so it is only called when a row is written. AppContainer
 *   builds this class in Application.onCreate, before the encrypted database is open
 *   (US-17); a row is only written when a session ends, and a session can only start
 *   after login, which needs the open database.
 * @param scope where those audit rows are written. It must outlive the screens
 *   (AppContainer's app scope): the session is cleared FIRST, which closes the
 *   screens, and only then is the row written, so clearing is never delayed by,
 *   or lost to, a slow database write.
 * @param now monotonic milliseconds. The app passes SystemClock.elapsedRealtime,
 *   which keeps counting while the phone sleeps and cannot be changed by the user
 *   (unlike the wall clock, which could be wound back to stretch a session).
 *   Tests pass the test scheduler's virtual time, so 5 minutes pass instantly.
 */
class SessionManager(
    private val audit: () -> AuditLogger,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    val timeoutMillis: Long = TIMEOUT_MILLIS,
) {

    private val _current = MutableStateFlow<Session?>(null)
    val current: StateFlow<Session?> = _current.asStateFlow()

    // @Volatile: written on the main thread by taps, read by the watcher coroutine.
    @Volatile private var lastInteraction = 0L

    // Set by a timeout, read once by the next Login screen to show "Session timed out".
    @Volatile private var timedOutNotice = false

    fun start(staff: Staff) {
        lastInteraction = now()
        timedOutNotice = false
        _current.value = Session(staff.id, staff.displayName, staff.role)
    }

    /**
     * Any touch or key press (MainActivity.onUserInteraction). Pushes the deadline
     * back to 5 minutes from now, unless the deadline has ALREADY passed: then the
     * session ends instead. Otherwise the first tap after the phone wakes from a
     * long sleep would quietly revive a session that should be over.
     */
    fun onUserInteraction() {
        if (_current.value == null) return
        if (expireIfIdle()) return
        lastInteraction = now()
    }

    /** The user logged out (or closed the app). */
    fun logout() = end(AuditAction.LOGOUT)

    /**
     * Ends the session if 5 minutes have passed since the last interaction, at
     * exactly 5:00 (remaining time 0), not before. Returns true if it ended it.
     * Called by the watcher, by every interaction, and when the app comes back
     * to the foreground (the watcher's delay pauses while the phone sleeps).
     */
    fun expireIfIdle(): Boolean {
        if (_current.value == null || remainingMillis() > 0) return false
        timedOutNotice = true
        end(AuditAction.SESSION_TIMEOUT)
        return true
    }

    /** True once after a timeout, so only the first Login screen shows the notice. */
    fun consumeTimedOutNotice(): Boolean {
        val notice = timedOutNotice
        timedOutNotice = false
        return notice
    }

    /**
     * Runs for the life of the app (AppContainer launches it once). While someone
     * is logged in it sleeps until their deadline and checks; while nobody is,
     * it waits. collectLatest restarts the loop for each new session and stops
     * it when the session ends.
     */
    suspend fun watchInactivity() {
        current.collectLatest { session ->
            if (session == null) return@collectLatest
            while (!expireIfIdle()) delay(remainingMillis())
        }
    }

    private fun remainingMillis(): Long = lastInteraction + timeoutMillis - now()

    /** Clears the session at once, then writes one audit row in [scope]. */
    private fun end(action: AuditAction) {
        val ended = _current.value ?: return
        _current.value = null
        scope.launch {
            audit().record(ended.staffId, action, entityType = AuditEntityType.STAFF, entityId = ended.staffId)
        }
    }

    companion object {
        /** SR-04: 5 minutes of inactivity. */
        const val TIMEOUT_MILLIS = 5 * 60 * 1000L
    }
}
