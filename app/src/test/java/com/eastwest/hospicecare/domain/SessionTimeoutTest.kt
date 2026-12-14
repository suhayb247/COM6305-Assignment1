package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.audit.FakeAuditLogDao
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.ui.testStaff
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * US-07 / SR-04: the session ends after exactly 5 minutes with no interaction.
 *
 * runTest gives a virtual clock: advanceTimeBy moves it forward instantly, and
 * SessionManager reads the same virtual time through `now`, so these tests take
 * milliseconds, not minutes. (advanceTimeBy stops just BEFORE the target time;
 * runCurrent then runs whatever is due at exactly that moment.)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionTimeoutTest {

    private val auditDao = FakeAuditLogDao()
    private val nurse = testStaff("nurse-1", Role.NURSE)

    /** A SessionManager on the test's virtual clock, with its watcher running. */
    private fun TestScope.sessions(): SessionManager {
        val sm = SessionManager({ AuditLogger(auditDao, MutableClock()) }, backgroundScope, now = { testScheduler.currentTime })
        backgroundScope.launch { sm.watchInactivity() } // cancelled automatically when the test ends
        return sm
    }

    private fun TestScope.advanceSeconds(seconds: Long) {
        advanceTimeBy(seconds * 1000)
        runCurrent()
    }

    @Test
    fun timeoutFiresAt5Minutes_notAt4_59() = runTest {
        val sm = sessions()
        sm.start(nurse)
        runCurrent()

        advanceSeconds(4 * 60 + 59)
        assertNotNull("still logged in at 4:59", sm.current.value)

        advanceSeconds(1)
        assertNull("logged out at 5:00", sm.current.value)
    }

    @Test
    fun interactionResetsTheTimer() = runTest {
        val sm = sessions()
        sm.start(nurse)
        advanceSeconds(4 * 60) // 4:00
        sm.onUserInteraction() // deadline moves to 9:00

        advanceSeconds(4 * 60 + 59) // 8:59: the original 5:00 deadline has long passed
        assertNotNull(sm.current.value)
        advanceSeconds(1) // 9:00
        assertNull(sm.current.value)
    }

    @Test
    fun manyInteractions_keepTheSessionAlive() = runTest {
        val sm = sessions()
        sm.start(nurse)
        repeat(10) {
            advanceSeconds(4 * 60 + 30)
            sm.onUserInteraction()
        }
        assertNotNull("45 busy minutes later", sm.current.value)
    }

    @Test
    fun timeout_clearsSession_auditsOnce_andShowsTheNoticeOnce() = runTest {
        val sm = sessions()
        sm.start(nurse)
        advanceSeconds(5 * 60)

        assertNull(sm.current.value)
        val row = auditDao.rows.single()
        assertEquals(AuditAction.SESSION_TIMEOUT.name, row.action)
        assertEquals("nurse-1", row.actorId)
        assertEquals(AuditOutcome.SUCCESS, row.outcome)
        assertTrue(sm.consumeTimedOutNotice())
        assertFalse("only the first Login screen shows it", sm.consumeTimedOutNotice())

        advanceSeconds(60 * 60) // nothing more happens while nobody is logged in
        assertEquals(1, auditDao.rows.size)
    }

    @Test
    fun logout_clearsSession_auditsOnce_andIsNotATimeout() = runTest {
        val sm = sessions()
        sm.start(nurse)
        advanceSeconds(60)
        sm.logout()
        runCurrent()

        assertNull(sm.current.value)
        assertEquals(AuditAction.LOGOUT.name, auditDao.rows.single().action)
        assertFalse(sm.consumeTimedOutNotice())
        advanceSeconds(10 * 60) // the old timer must not fire a timeout afterwards
        assertEquals(1, auditDao.rows.size)
        sm.logout() // logging out twice writes nothing more
        runCurrent()
        assertEquals(1, auditDao.rows.size)
    }

    /**
     * The phone slept through the deadline, so the watcher's delay never fired.
     * The first tap afterwards must END the session, not extend it.
     */
    @Test
    fun touchAfterTheDeadline_endsTheSession_doesNotRevive() = runTest {
        var clock = 0L
        val sm = SessionManager({ AuditLogger(auditDao, MutableClock()) }, backgroundScope, now = { clock })
        sm.start(nurse) // no watcher running: as if the phone were asleep
        clock = 5 * 60 * 1000L
        sm.onUserInteraction()
        runCurrent()

        assertNull(sm.current.value)
        assertEquals(AuditAction.SESSION_TIMEOUT.name, auditDao.rows.single().action)
    }

    /** MainActivity.onStart: back from the background after the deadline. */
    @Test
    fun expireIfIdle_onReturn_onlyAfterTheDeadline() = runTest {
        var clock = 0L
        val sm = SessionManager({ AuditLogger(auditDao, MutableClock()) }, backgroundScope, now = { clock })
        sm.start(nurse)
        clock = 5 * 60 * 1000L - 1
        assertFalse(sm.expireIfIdle())
        assertNotNull(sm.current.value)
        clock += 1
        assertTrue(sm.expireIfIdle())
        assertNull(sm.current.value)
    }

    @Test
    fun newLogin_afterTimeout_startsAFreshTimer_andClearsTheNotice() = runTest {
        val sm = sessions()
        sm.start(nurse)
        advanceSeconds(5 * 60)
        assertNull(sm.current.value)

        sm.start(nurse)
        runCurrent()
        assertFalse(sm.consumeTimedOutNotice())
        advanceSeconds(4 * 60 + 59)
        assertNotNull(sm.current.value)
        advanceSeconds(1)
        assertNull(sm.current.value)
    }
}
