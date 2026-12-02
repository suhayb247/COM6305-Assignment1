package com.eastwest.hospicecare.data

import android.database.sqlite.SQLiteConstraintException
import com.eastwest.hospicecare.data.dao.NextOfKinDao
import com.eastwest.hospicecare.data.dao.PatientDao
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import kotlinx.coroutines.flow.Flow
import java.security.SecureRandom
import java.time.Clock
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** Patient fields as entered on the form, already validated by the ViewModel. */
data class PatientDetails(
    val firstName: String,
    val lastName: String,
    val nhsFormatNumber: String,
    val dateOfBirth: LocalDate,
    val phone: String,
    val address: String,
    val referralDate: LocalDate,
    val admissionDate: LocalDate,
) {
    override fun toString(): String = "PatientDetails(***)" // no patient data in logs (SR-10)
}

data class NextOfKinDetails(val name: String, val relationship: String, val phone: String) {
    override fun toString(): String = "NextOfKinDetails(***)"
}

sealed interface SaveResult {
    data class Saved(val patientId: String) : SaveResult

    /** Another patient already has this NHS-format number (US-03). */
    data object DuplicateNhsNumber : SaveResult
}

/**
 * The only way the UI reads or changes patients (US-03, US-05).
 *
 * RBAC is not part of R1. In R2 (US-10) every public function here starts with a
 * PolicyCheck call, so a hidden button or a direct call cannot bypass it. The
 * TODO(R2-PolicyCheck) comments mark exactly where. Nothing is faked here: in R1,
 * any logged-in user can use these functions.
 *
 * There is no delete function, by design: patients are archived (US-05, LR-07).
 */
class PatientRepository(
    private val patientDao: PatientDao,
    private val nextOfKinDao: NextOfKinDao,
    private val clock: Clock,
    private val random: SecureRandom = SecureRandom(),
) {

    /** Active patients only; archived (DISCHARGED/DECEASED) ones are hidden (US-05). */
    fun observeActivePatients(): Flow<List<Patient>> {
        // TODO(R2-PolicyCheck): require VIEW_PATIENT_LIST, and for Nurse/Clinician/HCA
        //  return only patients on the user's care team (US-04 need-to-know).
        return patientDao.observeByStatus(PatientStatus.ACTIVE)
    }

    suspend fun getPatient(id: String): Patient? {
        // TODO(R2-PolicyCheck): require VIEW_PATIENT_DEMOGRAPHICS for this patient.
        return patientDao.findById(id)
    }

    suspend fun getNextOfKin(patientId: String): List<NextOfKin> {
        // TODO(R2-PolicyCheck): require VIEW_PATIENT_DEMOGRAPHICS for this patient.
        return nextOfKinDao.findForPatient(patientId)
    }

    suspend fun register(details: PatientDetails, nextOfKin: NextOfKinDetails): SaveResult {
        // TODO(R2-PolicyCheck): require REGISTER_PATIENT (Receptionist, Admin).
        val nhs = normaliseNhs(details.nhsFormatNumber)
        if (patientDao.findByNhsFormatNumber(nhs) != null) return SaveResult.DuplicateNhsNumber

        val now = clock.millis()
        val patient = Patient(
            id = UUID.randomUUID().toString(),
            hospiceNumber = newHospiceNumber(),
            nhsFormatNumber = nhs,
            firstName = details.firstName.trim(),
            lastName = details.lastName.trim(),
            dateOfBirth = details.dateOfBirth.toEpochDay(),
            phone = details.phone.trim(),
            address = details.address.trim(),
            referralDate = details.referralDate.toEpochDay(),
            admissionDate = details.admissionDate.toEpochDay(),
            status = PatientStatus.ACTIVE,
            createdAt = now,
            updatedAt = now,
        )
        val kin = NextOfKin(
            id = UUID.randomUUID().toString(),
            patientId = patient.id,
            name = nextOfKin.name.trim(),
            relationship = nextOfKin.relationship.trim(),
            phone = nextOfKin.phone.trim(),
        )
        return try {
            patientDao.insertWithNextOfKin(patient, kin)
            SaveResult.Saved(patient.id)
        } catch (e: SQLiteConstraintException) {
            // Backstop: the unique index caught a duplicate the check above missed
            // (for example two saves at the same moment). Nothing was written.
            SaveResult.DuplicateNhsNumber
        }
    }

    suspend fun update(patientId: String, details: PatientDetails, nextOfKin: NextOfKinDetails): SaveResult {
        // TODO(R2-PolicyCheck): require EDIT_PATIENT_DEMOGRAPHICS for this patient.
        val existing = patientDao.findById(patientId) ?: error("Patient not found")
        val nhs = normaliseNhs(details.nhsFormatNumber)
        val holder = patientDao.findByNhsFormatNumber(nhs)
        if (holder != null && holder.id != patientId) return SaveResult.DuplicateNhsNumber

        val updated = existing.copy(
            nhsFormatNumber = nhs,
            firstName = details.firstName.trim(),
            lastName = details.lastName.trim(),
            dateOfBirth = details.dateOfBirth.toEpochDay(),
            phone = details.phone.trim(),
            address = details.address.trim(),
            referralDate = details.referralDate.toEpochDay(),
            admissionDate = details.admissionDate.toEpochDay(),
            updatedAt = clock.millis(), // hospiceNumber, status and createdAt never change here
        )
        val currentKin = nextOfKinDao.findForPatient(patientId).firstOrNull()
        return try {
            if (currentKin != null) {
                patientDao.updateWithNextOfKin(
                    updated,
                    currentKin.copy(
                        name = nextOfKin.name.trim(),
                        relationship = nextOfKin.relationship.trim(),
                        phone = nextOfKin.phone.trim(),
                    ),
                )
            } else {
                patientDao.insertWithNextOfKin(
                    updated,
                    NextOfKin(UUID.randomUUID().toString(), patientId, nextOfKin.name.trim(),
                        nextOfKin.relationship.trim(), nextOfKin.phone.trim()),
                )
            }
            SaveResult.Saved(patientId)
        } catch (e: SQLiteConstraintException) {
            SaveResult.DuplicateNhsNumber
        }
    }

    /** Archives a patient: the record stays, but leaves the default list (US-05). */
    suspend fun archive(patientId: String, status: PatientStatus) {
        // TODO(R2-PolicyCheck): require ARCHIVE_PATIENT (Receptionist, Admin).
        require(status != PatientStatus.ACTIVE) { "Archive needs DISCHARGED or DECEASED" }
        val patient = patientDao.findById(patientId) ?: return
        patientDao.update(patient.copy(status = status, updatedAt = clock.millis()))
    }

    // Stored without spaces, so "999 000 0018" and "9990000018" count as the same number.
    private fun normaliseNhs(input: String): String = input.replace(" ", "")

    /**
     * Hospice number, for example "HC-482913": "HC-" plus 6 random digits from
     * SecureRandom. Random rather than sequential, so a number reveals nothing about
     * how many patients there are or when someone was admitted. Retries on the rare
     * collision; the unique index is the final guarantee.
     */
    private suspend fun newHospiceNumber(): String {
        repeat(20) {
            // Locale.ROOT: always ASCII digits, whatever language the phone uses.
            val candidate = String.format(Locale.ROOT, "HC-%06d", random.nextInt(1_000_000))
            if (!patientDao.existsByHospiceNumber(candidate)) return candidate
        }
        error("Could not generate a unique hospice number")
    }
}
