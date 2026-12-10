package com.eastwest.hospicecare.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import kotlinx.coroutines.flow.Flow

/**
 * Patient table access. There is deliberately no @Delete: patients are archived
 * by changing status, never removed (US-05, LR-07).
 *
 * RBAC is not checked here. The DAO only talks to SQLite; PatientRepository calls
 * PolicyCheck before calling any of these (US-10).
 */
@Dao
interface PatientDao {

    // ABORT: a duplicate hospice or NHS-format number fails instead of replacing a patient (US-03).
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(patient: Patient)

    // Used for edits and for archiving (status -> DISCHARGED or DECEASED).
    @Update
    suspend fun update(patient: Patient)

    @Query("SELECT * FROM patient WHERE id = :id")
    suspend fun findById(id: String): Patient?

    /**
     * Patients with the given status, sorted by name. Returns a Flow, so the list
     * screen updates automatically when a patient is added or archived.
     * The default list passes ACTIVE, which hides archived patients (US-05).
     */
    @Query("SELECT * FROM patient WHERE status = :status ORDER BY lastName, firstName")
    fun observeByStatus(status: PatientStatus = PatientStatus.ACTIVE): Flow<List<Patient>>

    /**
     * Need-to-know list (US-04): active patients whose care team includes [staffId].
     * Used for Clinicians, Nurses and HCAs. The JOIN does the filtering inside
     * SQLite, so other patients' rows are never even loaded into memory.
     */
    @Query(
        """
        SELECT patient.* FROM patient
        JOIN care_team ON care_team.patientId = patient.id
        WHERE care_team.staffId = :staffId AND patient.status = 'ACTIVE'
        ORDER BY patient.lastName, patient.firstName
        """,
    )
    fun observeActiveForStaff(staffId: String): Flow<List<Patient>>

    // These let the repository say which identifier is a duplicate before inserting,
    // so the form can show a clear message (US-03). The unique index is the backstop.
    @Query("SELECT EXISTS(SELECT 1 FROM patient WHERE nhsFormatNumber = :nhsFormatNumber)")
    suspend fun existsByNhsFormatNumber(nhsFormatNumber: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM patient WHERE hospiceNumber = :hospiceNumber)")
    suspend fun existsByHospiceNumber(hospiceNumber: String): Boolean

    /** Used to tell "this NHS number is mine" from "another patient has it" when editing. */
    @Query("SELECT * FROM patient WHERE nhsFormatNumber = :nhsFormatNumber LIMIT 1")
    suspend fun findByNhsFormatNumber(nhsFormatNumber: String): Patient?

    /**
     * Registers a patient and their next of kin together. An @Insert with several
     * parameters runs as ONE transaction: if either row fails (for example a
     * duplicate NHS number), neither is saved, so there is never a half-registered
     * patient.
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertWithNextOfKin(patient: Patient, nextOfKin: NextOfKin)

    /** Same idea for edits: patient and next of kin are updated together or not at all. */
    @Update
    suspend fun updateWithNextOfKin(patient: Patient, nextOfKin: NextOfKin)
}
