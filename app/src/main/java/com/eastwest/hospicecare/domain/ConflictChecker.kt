package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.AppointmentRow
import com.eastwest.hospicecare.data.entity.AppointmentStatus

/** A proposed booking: who, for whom, and when (epoch milliseconds). */
data class Slot(val staffId: String, val patientId: String, val start: Long, val end: Long)

/**
 * Double-booking detection (US-12, 05-architecture "Conflict detection rule").
 *
 * A booking clashes when it shares the staff member OR the patient with a
 * non-cancelled appointment and the times overlap:
 *
 *     new.start < existing.end  AND  new.end > existing.start
 *
 * Strict comparisons mean back-to-back bookings (09:00-10:00 then 10:00-11:00)
 * are allowed. When an appointment is edited, its own row is ignored, so moving
 * it by ten minutes does not clash with its old time.
 *
 * Two layers, on purpose:
 *  - [findCandidates] is the parameterised DAO query (AppointmentDao.findClashes),
 *    which does the filtering inside SQLite so only possible clashes are loaded.
 *  - [clashes] is the same rule in plain Kotlin. It is applied again to whatever
 *    the query returns, and it is what the unit tests check case by case. This
 *    can only drop a false "clash", never find one the query missed, so the SQL
 *    itself is checked by AppointmentDaoTest on a device.
 */
class ConflictChecker(
    private val findCandidates: suspend (slot: Slot, excludeId: String?) -> List<AppointmentRow>,
) {

    /** Every existing appointment the [slot] would clash with; empty means "OK to save". */
    suspend fun conflictsFor(slot: Slot, excludeId: String? = null): List<AppointmentRow> =
        findCandidates(slot, excludeId).filter { clashes(slot, it, excludeId) }

    companion object {
        /** Two time ranges overlap. Touching ends (a.end == b.start) is not an overlap. */
        fun overlaps(start: Long, end: Long, otherStart: Long, otherEnd: Long): Boolean =
            start < otherEnd && end > otherStart

        /** The US-12 rule for one existing appointment. */
        fun clashes(slot: Slot, existing: AppointmentRow, excludeId: String? = null): Boolean =
            existing.id != excludeId &&
                existing.status != AppointmentStatus.CANCELLED &&
                (existing.staffId == slot.staffId || existing.patientId == slot.patientId) &&
                overlaps(slot.start, slot.end, existing.startTime, existing.endTime)
    }
}
