package com.eastwest.hospicecare.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eastwest.hospicecare.data.entity.Appointment
import com.eastwest.hospicecare.data.entity.AppointmentRow
import kotlinx.coroutines.flow.Flow

/**
 * Appointment table access (US-11, US-12). Every value is bound with a
 * :placeholder (SR-08); the fixed 'CANCELLED' text is not user input.
 * There is no @Delete: appointments are cancelled, never removed.
 *
 * RBAC is not checked here; AppointmentRepository calls PolicyCheck first and
 * picks the list query that matches the user's scope.
 */
@Dao
interface AppointmentDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(appointment: Appointment)

    @Update
    suspend fun update(appointment: Appointment)

    @Query("SELECT * FROM appointment WHERE id = :id")
    suspend fun findById(id: String): Appointment?

    /**
     * The conflict query (US-12, 05-architecture). Returns every non-cancelled
     * booking that shares the staff member OR the patient and overlaps the new
     * time: newStart < existingEnd AND newEnd > existingStart. Strict `<` and `>`
     * mean back-to-back bookings (one ends exactly when the next starts) do not
     * clash. [excludeId] is the appointment being edited, so it does not clash
     * with its own old time; null when booking a new one.
     */
    @Query(
        """
        SELECT $ROW_COLUMNS $ROW_FROM
        WHERE a.status != 'CANCELLED'
          AND (:excludeId IS NULL OR a.id != :excludeId)
          AND (a.staffId = :staffId OR a.patientId = :patientId)
          AND a.startTime < :end AND a.endTime > :start
        ORDER BY a.startTime
        """,
    )
    suspend fun findClashes(staffId: String, patientId: String, start: Long, end: Long, excludeId: String?): List<AppointmentRow>

    @Query("SELECT $ROW_COLUMNS $ROW_FROM WHERE a.id = :id")
    suspend fun findRow(id: String): AppointmentRow?

    // ---- Lists, one per RBAC scope -------------------------------------------
    // All three take the same filters: start time in [from, to) and, if
    // patientId is not null, only that patient.

    /** Scope ALL (Admin, Receptionist): every appointment. */
    @Query(
        """
        SELECT $ROW_COLUMNS $ROW_FROM
        WHERE a.startTime >= :from AND a.startTime < :to
          AND (:patientId IS NULL OR a.patientId = :patientId)
        ORDER BY a.startTime
        """,
    )
    fun observeAll(from: Long, to: Long, patientId: String?): Flow<List<AppointmentRow>>

    /** Scope CARE_TEAM (Clinician, Nurse): appointments of patients on [staffId]'s care team. */
    @Query(
        """
        SELECT $ROW_COLUMNS $ROW_FROM
        WHERE a.patientId IN (SELECT patientId FROM care_team WHERE staffId = :staffId)
          AND a.startTime >= :from AND a.startTime < :to
          AND (:patientId IS NULL OR a.patientId = :patientId)
        ORDER BY a.startTime
        """,
    )
    fun observeForCareTeam(staffId: String, from: Long, to: Long, patientId: String?): Flow<List<AppointmentRow>>

    /** Scope OWN (HCA): only appointments where [staffId] is the assigned staff member. */
    @Query(
        """
        SELECT $ROW_COLUMNS $ROW_FROM
        WHERE a.staffId = :staffId
          AND a.startTime >= :from AND a.startTime < :to
          AND (:patientId IS NULL OR a.patientId = :patientId)
        ORDER BY a.startTime
        """,
    )
    fun observeOwn(staffId: String, from: Long, to: Long, patientId: String?): Flow<List<AppointmentRow>>

    companion object {
        // Shared parts of the SELECT for AppointmentRow, so every query returns the
        // same columns. These are compile-time constants, not user input.
        const val ROW_COLUMNS =
            "a.id, a.patientId, p.firstName AS patientFirstName, p.lastName AS patientLastName, " +
                "a.staffId, s.displayName AS staffName, a.startTime, a.endTime, a.type, a.location, a.status"
        const val ROW_FROM =
            "FROM appointment a JOIN patient p ON p.id = a.patientId JOIN staff s ON s.id = a.staffId"
    }
}
