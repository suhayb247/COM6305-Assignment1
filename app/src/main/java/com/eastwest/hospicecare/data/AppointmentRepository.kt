package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.dao.AppointmentDao
import com.eastwest.hospicecare.data.dao.CareTeamDao
import com.eastwest.hospicecare.data.dao.PatientDao
import com.eastwest.hospicecare.data.dao.StaffDao
import com.eastwest.hospicecare.data.dao.VisitDao
import com.eastwest.hospicecare.data.entity.Appointment
import com.eastwest.hospicecare.data.entity.AppointmentRow
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.AppointmentType
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.CareTeamMember
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.AppointmentField
import com.eastwest.hospicecare.domain.AppointmentRules
import com.eastwest.hospicecare.domain.ConflictChecker
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.Scope
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.Slot
import com.eastwest.hospicecare.domain.orThrow
import com.eastwest.hospicecare.domain.ValidationResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.time.Clock
import java.util.UUID

/** A booking as entered on the form. Times are epoch milliseconds. */
data class AppointmentDraft(
    val patientId: String,
    val staffId: String,
    val start: Long,
    val end: Long,
    val type: AppointmentType,
    val location: String,
) {
    override fun toString(): String = "AppointmentDraft(***)" // the location may be a home address (SR-10)
}

/**
 * A clashing booking, as shown on the form (US-12: "the clashing booking is
 * shown"). [patientLabel] is the patient's name only if the user may read that
 * patient; otherwise "Another patient", so a Nurse checking a colleague's diary
 * does not learn who else that colleague is visiting.
 */
data class Clash(
    val appointmentId: String,
    val startTime: Long,
    val endTime: Long,
    val staffName: String,
    val patientLabel: String,
    val sameStaff: Boolean,
    val samePatient: Boolean,
)

sealed interface BookingResult {
    data class Saved(val appointmentId: String) : BookingResult

    /** Field errors to show inline; nothing was saved. */
    data class Invalid(val errors: Map<AppointmentField, String>) : BookingResult

    /** The time clashes with these bookings (US-12); nothing was saved. */
    data class Conflict(val clashes: List<Clash>) : BookingResult

    /** Only BOOKED appointments can be edited or cancelled. */
    data object NotEditable : BookingResult
}

/**
 * The only way the UI reads or changes appointments (US-11, US-12).
 *
 * RBAC (US-10, SR-05): every public function calls PolicyCheck for the logged-in
 * user before reading or writing. For one appointment, both its patient and its
 * assigned staff member go to PolicyCheck, so care-team scope (Clinician, Nurse)
 * and own scope (HCA) are both checked against the real row.
 *
 * Looking up an appointment that does not exist gives the same AccessDenied as
 * one the user may not see, so IDs cannot be probed.
 *
 * Nothing is deleted: cancel is a status change.
 *
 * Audit (US-18): book, reschedule and cancel each write one row with the
 * appointment's ID, after the change is saved. Rejected bookings (rules,
 * clashes) change nothing and write nothing.
 */
class AppointmentRepository(
    private val appointmentDao: AppointmentDao,
    private val visitDao: VisitDao,
    private val patientDao: PatientDao,
    private val staffDao: StaffDao,
    private val careTeamDao: CareTeamDao,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    private val clock: Clock,
    private val auditLogger: AuditLogger,
    private val conflictChecker: ConflictChecker = ConflictChecker { slot, excludeId ->
        appointmentDao.findClashes(slot.staffId, slot.patientId, slot.start, slot.end, excludeId)
    },
) {

    private val session get() = sessionManager.current.value

    private suspend fun requirePermission(permission: Permission, patientId: String? = null, ownerStaffId: String? = null) =
        policy.require(session, permission, patientId, ownerStaffId).orThrow()

    private suspend fun audit(action: AuditAction, appointmentId: String) = auditLogger.record(
        session?.staffId, action, entityType = AuditEntityType.APPOINTMENT, entityId = appointmentId,
    )

    /** Loads an appointment the user is about to act on; missing looks the same as denied. */
    private suspend fun load(id: String): Appointment =
        appointmentDao.findById(id) ?: throw AccessDeniedException("Not permitted")

    /**
     * Appointments the user may see, optionally only those starting in [from, to)
     * and only one patient. The query matches the user's scope: ALL sees every
     * booking, CARE_TEAM only their patients', OWN only their own.
     */
    fun observeAppointments(from: Long? = null, to: Long? = null, patientId: String? = null): Flow<List<AppointmentRow>> =
        flow {
            requirePermission(Permission.APPOINTMENT_READ)
            val user = requireNotNull(session)
            val start = from ?: Long.MIN_VALUE
            val end = to ?: Long.MAX_VALUE
            val rows = when (policy.scopeFor(user.role, Permission.APPOINTMENT_READ)) {
                Scope.ALL -> appointmentDao.observeAll(start, end, patientId)
                Scope.CARE_TEAM -> appointmentDao.observeForCareTeam(user.staffId, start, end, patientId)
                else -> appointmentDao.observeOwn(user.staffId, start, end, patientId)
            }
            emitAll(rows)
        }

    suspend fun getAppointment(id: String): AppointmentRow {
        val appointment = load(id)
        requirePermission(Permission.APPOINTMENT_READ, appointment.patientId, appointment.staffId)
        return appointmentDao.findRow(id) ?: throw AccessDeniedException("Not permitted")
    }

    /** Active Clinicians, Nurses and HCAs, for the staff picker (name and role only). */
    suspend fun bookableStaff(): List<CareTeamMember> {
        requirePermission(Permission.APPOINTMENT_MANAGE)
        return staffDao.findAssignable()
    }

    /** US-11: book a new appointment. Checks permission, then the rules, then clashes (US-12). */
    suspend fun book(draft: AppointmentDraft): BookingResult {
        requirePermission(Permission.APPOINTMENT_MANAGE, draft.patientId)
        val now = clock.millis()
        validate(draft, now, checkNotPast = true)?.let { return it }
        conflicts(draft, excludeId = null)?.let { return it }

        val appointment = Appointment(
            id = UUID.randomUUID().toString(),
            patientId = draft.patientId,
            staffId = draft.staffId,
            startTime = draft.start,
            endTime = draft.end,
            type = draft.type,
            location = draft.location.trim(),
            status = AppointmentStatus.BOOKED,
            createdBy = requireNotNull(session).staffId,
            createdAt = now,
            updatedAt = now,
        )
        appointmentDao.insert(appointment)
        audit(AuditAction.APPOINTMENT_BOOK, appointment.id)
        return BookingResult.Saved(appointment.id)
    }

    /**
     * Edits a BOOKED appointment. The user needs APPOINTMENT_MANAGE for the
     * current patient and, if the patient changes, for the new one too. The
     * appointment's own row is ignored by the clash check.
     */
    suspend fun reschedule(id: String, draft: AppointmentDraft): BookingResult {
        val existing = load(id)
        requirePermission(Permission.APPOINTMENT_MANAGE, existing.patientId)
        if (draft.patientId != existing.patientId) requirePermission(Permission.APPOINTMENT_MANAGE, draft.patientId)
        if (existing.status != AppointmentStatus.BOOKED || visitDao.findForAppointment(id) != null) {
            return BookingResult.NotEditable
        }
        val now = clock.millis()
        validate(draft, now, checkNotPast = draft.start != existing.startTime)?.let { return it }
        conflicts(draft, excludeId = id)?.let { return it }

        appointmentDao.update(
            existing.copy(
                patientId = draft.patientId,
                staffId = draft.staffId,
                startTime = draft.start,
                endTime = draft.end,
                type = draft.type,
                location = draft.location.trim(),
                updatedAt = now, // id, status, createdBy and createdAt never change here
            ),
        )
        audit(AuditAction.APPOINTMENT_RESCHEDULE, id)
        return BookingResult.Saved(id)
    }

    /**
     * Cancels a BOOKED appointment (Receptionist only, matrix "A"). The row stays
     * with status CANCELLED and no longer blocks the time slot. A visit that has
     * already been checked in cannot be cancelled.
     */
    suspend fun cancel(id: String): BookingResult {
        val existing = load(id)
        requirePermission(Permission.APPOINTMENT_CANCEL, existing.patientId, existing.staffId)
        if (existing.status != AppointmentStatus.BOOKED || visitDao.findForAppointment(id) != null) {
            return BookingResult.NotEditable
        }
        appointmentDao.update(existing.copy(status = AppointmentStatus.CANCELLED, updatedAt = clock.millis()))
        audit(AuditAction.APPOINTMENT_CANCEL, id)
        return BookingResult.Saved(id)
    }

    /**
     * US-11 rules. Returns Invalid with every failing field, or null if all pass.
     *
     * Care-team rule (R2 fix, 04-rbac-matrix.md "Changes in R2"): the booked staff
     * member must be on the patient's care team. Otherwise a Receptionist could
     * send a nurse to a patient whose record that nurse is not allowed to open.
     * It is only checked once the staff member and patient are themselves valid,
     * so the form shows one clear message per field. It applies to reschedules
     * too: moving a booking re-checks the team as it is now.
     */
    private suspend fun validate(draft: AppointmentDraft, now: Long, checkNotPast: Boolean): BookingResult.Invalid? {
        val errors = AppointmentRules.validateTimes(draft.start, draft.end, now, checkNotPast).toMutableMap()
        val staffError = AppointmentRules.validateStaff(staffDao.findById(draft.staffId))
        staffError?.let { errors[AppointmentField.STAFF] = it }
        val patient = patientDao.findById(draft.patientId)
        val patientActive = patient != null && patient.status == PatientStatus.ACTIVE
        if (!patientActive) {
            errors[AppointmentField.PATIENT] = "Choose an active patient"
        }
        if (staffError == null && patientActive && !careTeamDao.isMember(draft.patientId, draft.staffId)) {
            errors[AppointmentField.STAFF] = AppointmentRules.NOT_ON_CARE_TEAM
        }
        (AppointmentRules.validateLocation(draft.location.trim()) as? ValidationResult.Invalid)
            ?.let { errors[AppointmentField.LOCATION] = it.message }
        return if (errors.isEmpty()) null else BookingResult.Invalid(errors)
    }

    /** US-12. Returns Conflict listing the clashing bookings, or null if the slot is free. */
    private suspend fun conflicts(draft: AppointmentDraft, excludeId: String?): BookingResult.Conflict? {
        val slot = Slot(draft.staffId, draft.patientId, draft.start, draft.end)
        val clashes = conflictChecker.conflictsFor(slot, excludeId)
        if (clashes.isEmpty()) return null
        return BookingResult.Conflict(
            clashes.map { row ->
                // allows(), not require(): this only decides what to show, so a "no" is not audited as a denial.
                val canSeePatient = policy.allows(session, Permission.PATIENT_READ, row.patientId)
                Clash(
                    appointmentId = row.id,
                    startTime = row.startTime,
                    endTime = row.endTime,
                    staffName = row.staffName,
                    patientLabel = if (canSeePatient) "${row.patientLastName}, ${row.patientFirstName}" else "Another patient",
                    sameStaff = row.staffId == draft.staffId,
                    samePatient = row.patientId == draft.patientId,
                )
            },
        )
    }
}
