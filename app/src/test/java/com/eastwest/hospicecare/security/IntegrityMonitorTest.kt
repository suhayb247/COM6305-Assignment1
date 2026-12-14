package com.eastwest.hospicecare.security

import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.audit.FakeAuditLogDao
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.AuditOutcome
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** SR-16: warn and audit once per app start; never block. */
class IntegrityMonitorTest {

    private val dao = FakeAuditLogDao()
    private val audit = AuditLogger(dao, Clock.fixed(Instant.parse("2026-12-14T09:00:00Z"), ZoneOffset.UTC))
    private var checksRun = 0

    private fun monitor(vararg issues: IntegrityIssue) = IntegrityMonitor(
        check = { checksRun++; issues.toSet() },
        audit = { audit },
    )

    @Test
    fun beforeTheChecksRun_thereIsNoDecision() {
        assertNull(monitor().decision.value)
    }

    @Test
    fun failedChecks_warn_andWriteOneAuditRow_withCodesOnly() = runTest {
        // Given in reverse order: the row lists them in a fixed (declaration) order.
        val m = monitor(IntegrityIssue.EMULATOR, IntegrityIssue.ROOTED)
        m.runOnce()

        assertEquals(
            IntegrityDecision.Warn(setOf(IntegrityIssue.ROOTED, IntegrityIssue.EMULATOR)),
            m.decision.value,
        )
        val row = dao.rows.single()
        assertEquals(AuditAction.INTEGRITY_WARNING.name, row.action)
        assertNull("nobody is logged in at app start", row.actorId)
        assertEquals(AuditEntityType.DEVICE, row.entityType)
        assertEquals("ROOTED,EMULATOR", row.entityId)
        assertEquals(AuditOutcome.FAILED, row.outcome)
    }

    @Test
    fun cleanDevice_isTrusted_andWritesNothing() = runTest {
        val m = monitor()
        m.runOnce()
        assertEquals(IntegrityDecision.Trusted, m.decision.value)
        assertEquals(0, dao.rows.size)
    }

    @Test
    fun secondCall_doesNotCheckOrAuditAgain() = runTest {
        // e.g. the activity is recreated on rotation: one row per app start, not per screen.
        val m = monitor(IntegrityIssue.DEBUGGER)
        m.runOnce()
        m.runOnce()
        assertEquals(1, checksRun)
        assertEquals(1, dao.rows.size)
    }
}
