package com.eastwest.hospicecare.data

import android.database.sqlite.SQLiteConstraintException
import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.dao.AppointmentDao
import com.eastwest.hospicecare.data.dao.VisitDao
import com.eastwest.hospicecare.data.entity.Appointment
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.Visit
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.AppointmentRules
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.ValidationResult
import com.eastwest.hospicecare.domain.orThrow
import java.time.Clock
import java.util.UUID

/**
 * A visit as the user may see it. [outcome] is null and [outcomeHidden] is true
 * for roles with time-only access (Receptionist, Admin): they see whether and
 * when the visit happened, never the clinical notes.
 */
data class VisitView(
    val checkIn: Long,
    val checkOut: Long?,
    val outcome: String?,
    val outcomeHidden: Boolean,
) {
    override fun toString(): String = "VisitView(checkedOut=${checkOut != null})" // no outcome in logs
}

sealed interface VisitResult {
    data object Done : VisitResult

    /** The action is not possible now; [message] is safe to show (no patient data). */
    data class Rejected(val message: String) : VisitResult
}

/**
 * Check-in, check-out and reading visits (US-13).
 *
 * RBAC: every function loads the appointment, then asks PolicyCheck with both
 * its patient and its assigned staff member:
 *  - Clinician, Nurse (T): the patient must be on their care team.
 *  - HCA (O): they must be the appointment's assigned staff member.
 * A missing appointment gives the same AccessDenied as a forbidden one.
 *
 * Times come from the device clock, not from the user, so a visit cannot be
 * backdated from the screen.
 *
 * Audit (US-18): check-in and check-out each write one row with the visit's ID.
 * The outcome notes are clinical text and never go near the audit trail.
 */
class VisitRepository(
    private val visitDao: VisitDao,
    private val appointmentDao: AppointmentDao,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    private val clock: Clock,
    private val auditLogger: AuditLogger,
) {

    private val session get() = sessionManager.current.value

    private suspend fun requireFor(permission: Permission, appointment: Appointment) =
        policy.require(session, permission, appointment.patientId, appointment.staffId).orThrow()

    private suspend fun audit(action: AuditAction, visitId: String) = auditLogger.record(
        session?.staffId, action, entityType = AuditEntityType.VISIT, entityId = visitId,
    )

    private suspend fun load(appointmentId: String): Appointment =
        appointmentDao.findById(appointmentId) ?: throw AccessDeniedException("Not permitted")

    /**
     * The visit for an appointment, or null if nobody has checked in yet. Roles
     * with VISIT_READ get the full visit; roles with only VISIT_TIME_READ get the
     * times with the outcome removed here, before it reaches the UI.
     */
    suspend fun getVisit(appointmentId: String): VisitView? {
        val appointment = load(appointmentId)
        val role = session?.role
        val full = role != null && policy.scopeFor(role, Permission.VISIT_READ) != null
        requireFor(if (full) Permission.VISIT_READ else Permission.VISIT_TIME_READ, appointment)
        val visit = visitDao.findForAppointment(appointmentId) ?: return null
        return VisitView(
            checkIn = visit.checkIn,
            checkOut = visit.checkOut,
            outcome = if (full) visit.outcome else null,
            outcomeHidden = !full,
        )
    }

    /** Starts the visit now. Only for a BOOKED appointment, and only once. */
    suspend fun checkIn(appointmentId: String): VisitResult {
        val appointment = load(appointmentId)
        requireFor(Permission.VISIT_RECORD, appointment)
        if (appointment.status != AppointmentStatus.BOOKED) {
            return VisitResult.Rejected("Only a booked appointment can be checked in")
        }
        if (visitDao.findForAppointment(appointmentId) != null) return VisitResult.Rejected(ALREADY_CHECKED_IN)
        return try {
            val visit = Visit(id = UUID.randomUUID().toString(), appointmentId = appointmentId, checkIn = clock.millis())
            visitDao.insert(visit)
            audit(AuditAction.VISIT_CHECK_IN, visit.id)
            VisitResult.Done
        } catch (e: SQLiteConstraintException) {
            // Backstop: the unique index caught a second check-in made at the same moment.
            VisitResult.Rejected(ALREADY_CHECKED_IN)
        }
    }

    /**
     * Ends the visit now with outcome notes, and marks the appointment COMPLETED
     * in the same transaction. US-13: check-out must be after check-in.
     */
    suspend fun checkOut(appointmentId: String, outcome: String): VisitResult {
        val appointment = load(appointmentId)
        requireFor(Permission.VISIT_RECORD, appointment)
        val visit = visitDao.findForAppointment(appointmentId)
            ?: return VisitResult.Rejected("Check in before checking out")
        if (visit.checkOut != null) return VisitResult.Rejected("This visit is already checked out")

        val notes = outcome.trim()
        (AppointmentRules.validateOutcome(notes) as? ValidationResult.Invalid)?.let { return VisitResult.Rejected(it.message) }
        val now = clock.millis()
        (AppointmentRules.validateCheckOut(visit.checkIn, now) as? ValidationResult.Invalid)
            ?.let { return VisitResult.Rejected(it.message) }

        visitDao.checkOut(
            visit.copy(checkOut = now, outcome = notes),
            appointment.copy(status = AppointmentStatus.COMPLETED, updatedAt = now),
        )
        audit(AuditAction.VISIT_CHECK_OUT, visit.id)
        return VisitResult.Done
    }

    private companion object {
        const val ALREADY_CHECKED_IN = "This visit is already checked in"
    }
}
