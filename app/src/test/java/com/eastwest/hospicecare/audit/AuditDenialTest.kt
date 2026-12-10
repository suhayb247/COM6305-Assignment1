package com.eastwest.hospicecare.audit

import com.eastwest.hospicecare.data.AppointmentTestFixture
import com.eastwest.hospicecare.data.BookingResult
import com.eastwest.hospicecare.data.assertDenied
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.Permission
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * US-18, US-10 ("denied attempts are audited"), MUC-02: every PolicyCheck denial
 * writes exactly one DENIED row naming the actor, the permission asked for and the
 * patient, and nothing more.
 */
class AuditDenialTest {

    private val f = AppointmentTestFixture()
    private val audit get() = f.env.auditDao

    @Before
    fun setUp() = runTest { f.setUp() }

    /** Rows written by [block] alone, so set-up rows do not count. */
    private suspend fun rowsFrom(block: suspend () -> Unit): List<com.eastwest.hospicecare.data.entity.AuditLog> {
        val before = audit.rows.size
        block()
        return audit.rows.drop(before)
    }

    @Test
    fun nurseOpeningPatientOffTeam_writesOneDeniedRow() = runTest {
        f.env.loginAs(Role.NURSE, "nurse-1")
        val rows = rowsFrom { assertDenied { f.env.repository.getPatient(f.offTeam) } }

        val row = rows.single()
        assertEquals("nurse-1", row.actorId)
        assertEquals(Permission.PATIENT_READ.name, row.action)
        assertEquals(AuditOutcome.DENIED, row.outcome)
        assertEquals(AuditEntityType.PATIENT, row.entityType)
        assertEquals(f.offTeam, row.entityId)
        assertEquals(f.clock.millis(), row.timestamp)
    }

    @Test
    fun receptionistManagingStaff_isAuditedWithNoEntity() = runTest {
        f.env.loginAs(Role.RECEPTIONIST)
        val rows = rowsFrom { assertDenied { f.env.repository.addToCareTeam(f.onTeam, "nurse-2") } }
        val row = rows.single()
        assertEquals(Permission.CARE_TEAM_MANAGE.name, row.action)
        assertEquals("receptionist", row.actorId)
        assertEquals(AuditOutcome.DENIED, row.outcome)
    }

    @Test
    fun hcaCancelling_andAdminBooking_areEachAudited() = runTest {
        val id = f.bookAsReceptionist(f.onTeam, "hca-1")
        f.env.loginAs(Role.HCA, "hca-1")
        val hca = rowsFrom { assertDenied { f.appointments.cancel(id) } }.single()
        assertEquals(Permission.APPOINTMENT_CANCEL.name, hca.action)

        f.env.loginAs(Role.ADMIN)
        val admin = rowsFrom { assertDenied { f.appointments.book(f.draft(f.onTeam, "nurse-1", 12, 13)) } }.single()
        assertEquals(Permission.APPOINTMENT_MANAGE.name, admin.action)
        assertEquals("admin", admin.actorId)
    }

    @Test
    fun noSession_isAuditedWithNullActor() = runTest {
        f.env.sessionManager.logout()
        val row = rowsFrom { assertDenied { f.env.repository.getPatient(f.onTeam) } }.single()
        assertNull(row.actorId)
        assertEquals(AuditOutcome.DENIED, row.outcome)
    }

    @Test
    fun allowedCalls_writeNoDeniedRows() = runTest {
        f.env.loginAs(Role.NURSE, "nurse-1")
        val rows = rowsFrom { f.env.repository.getPatient(f.onTeam) }
        assertTrue(rows.isEmpty())
    }

    /**
     * A clash with a patient the nurse may not see shows "Another patient". That
     * is a display decision (PolicyCheck.allows), not an access attempt, so it must
     * not appear as a denial.
     */
    @Test
    fun hiddenNameInClash_isNotAuditedAsDenial() = runTest {
        f.bookThenRemoveFromTeam(f.offTeam, "nurse-1", 10, 11)
        f.env.loginAs(Role.NURSE, "nurse-1")
        val rows = rowsFrom {
            assertTrue(f.appointments.book(f.draft(f.onTeam, "nurse-1", 10, 11)) is BookingResult.Conflict)
        }
        assertFalse(rows.any { it.outcome == AuditOutcome.DENIED })
    }
}
