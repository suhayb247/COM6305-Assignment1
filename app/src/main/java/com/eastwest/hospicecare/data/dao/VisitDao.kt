package com.eastwest.hospicecare.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eastwest.hospicecare.data.entity.Appointment
import com.eastwest.hospicecare.data.entity.Visit

/**
 * Visit table access (US-13). No @Delete: a visit record is never removed.
 * RBAC is not checked here; VisitRepository calls PolicyCheck first.
 */
@Dao
interface VisitDao {

    // ABORT: the unique index on appointmentId makes a second check-in fail.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(visit: Visit)

    @Query("SELECT * FROM visit WHERE appointmentId = :appointmentId")
    suspend fun findForAppointment(appointmentId: String): Visit?

    /**
     * Check-out: saves the visit's check-out time and outcome AND marks the
     * appointment COMPLETED. An @Update with several parameters runs as ONE
     * transaction, so there is never a checked-out visit on a BOOKED appointment.
     */
    @Update
    suspend fun checkOut(visit: Visit, appointment: Appointment)
}
