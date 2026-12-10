package com.eastwest.hospicecare.data

import android.database.sqlite.SQLiteConstraintException
import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.dao.CareTeamDao
import com.eastwest.hospicecare.data.dao.NextOfKinDao
import com.eastwest.hospicecare.data.dao.PatientDao
import com.eastwest.hospicecare.data.dao.StaffDao
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.CareTeamMember
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.Scope
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.orThrow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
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
 * The only way the UI reads or changes patients and their care teams (US-03,
 * US-04, US-05).
 *
 * RBAC (US-10, SR-05): every public function starts with a PolicyCheck call for
 * the logged-in user. A denial throws AccessDeniedException before any data is
 * read or written, so a hidden button, a typed-in route or a direct call (as the
 * tests do) cannot get round it.
 *
 * Checks happen BEFORE looking the patient up, so a Nurse asking for a patient
 * outside their team gets the same denial whether or not that patient exists.
 *
 * There is no delete function for patients, by design: they are archived (US-05).
 *
 * Audit (US-18): each successful create, update, archive and care-team change
 * writes one row with the patient's ID only. A refused call is audited by
 * PolicyCheck instead.
 */
class PatientRepository(
    private val patientDao: PatientDao,
    private val nextOfKinDao: NextOfKinDao,
    private val careTeamDao: CareTeamDao,
    private val staffDao: StaffDao,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    private val clock: Clock,
    private val auditLogger: AuditLogger,
    private val random: SecureRandom = SecureRandom(),
) {

    // The logged-in user at the moment of the call. PolicyCheck denies null.
    private val session get() = sessionManager.current.value

    private suspend fun requirePermission(permission: Permission, patientId: String? = null) =
        policy.require(session, permission, patientId).orThrow()

    /** One SUCCESS row for the logged-in user. Called only after the change is saved. */
    private suspend fun audit(action: AuditAction, entityType: AuditEntityType, entityId: String) =
        auditLogger.record(session?.staffId, action, entityType = entityType, entityId = entityId)

    /**
     * Active patients the user may see; archived ones are hidden (US-05).
     * Need-to-know (US-04): roles with ALL scope (Admin, Receptionist) get every
     * active patient; care-team roles get only patients on their own team.
     *
     * `flow { }` runs the check when the screen starts collecting, so the check
     * uses whoever is logged in at that moment.
     */
    fun observeActivePatients(): Flow<List<Patient>> = flow {
        requirePermission(Permission.PATIENT_READ)
        val user = requireNotNull(session)
        val list = when (policy.scopeFor(user.role, Permission.PATIENT_READ)) {
            Scope.ALL -> patientDao.observeByStatus(PatientStatus.ACTIVE)
            else -> patientDao.observeActiveForStaff(user.staffId)
        }
        emitAll(list)
    }

    suspend fun getPatient(id: String): Patient? {
        requirePermission(Permission.PATIENT_READ, id)
        return patientDao.findById(id)
    }

    suspend fun getNextOfKin(patientId: String): List<NextOfKin> {
        requirePermission(Permission.PATIENT_READ, patientId)
        return nextOfKinDao.findForPatient(patientId)
    }

    suspend fun register(details: PatientDetails, nextOfKin: NextOfKinDetails): SaveResult {
        requirePermission(Permission.PATIENT_CREATE)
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
            audit(AuditAction.PATIENT_CREATE, AuditEntityType.PATIENT, patient.id)
            SaveResult.Saved(patient.id)
        } catch (e: SQLiteConstraintException) {
            // Backstop: the unique index caught a duplicate the check above missed
            // (for example two saves at the same moment). Nothing was written.
            SaveResult.DuplicateNhsNumber
        }
    }

    /**
     * Saves edited demographics and next of kin. Clinicians and Nurses may edit
     * demographics but only READ next of kin (matrix), so if the next-of-kin
     * values changed, NEXT_OF_KIN_UPDATE is checked as well.
     */
    suspend fun update(patientId: String, details: PatientDetails, nextOfKin: NextOfKinDetails): SaveResult {
        requirePermission(Permission.PATIENT_UPDATE, patientId)
        val existing = patientDao.findById(patientId) ?: error("Patient not found")
        val currentKin = nextOfKinDao.findForPatient(patientId).firstOrNull()
        val kinChanged = currentKin == null ||
            currentKin.name != nextOfKin.name.trim() ||
            currentKin.relationship != nextOfKin.relationship.trim() ||
            currentKin.phone != nextOfKin.phone.trim()
        if (kinChanged) requirePermission(Permission.NEXT_OF_KIN_UPDATE, patientId)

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
            audit(AuditAction.PATIENT_UPDATE, AuditEntityType.PATIENT, patientId)
            SaveResult.Saved(patientId)
        } catch (e: SQLiteConstraintException) {
            SaveResult.DuplicateNhsNumber
        }
    }

    /** Archives a patient: the record stays, but leaves the default list (US-05). */
    suspend fun archive(patientId: String, status: PatientStatus) {
        requirePermission(Permission.PATIENT_ARCHIVE, patientId)
        require(status != PatientStatus.ACTIVE) { "Archive needs DISCHARGED or DECEASED" }
        val patient = patientDao.findById(patientId) ?: return
        patientDao.update(patient.copy(status = status, updatedAt = clock.millis()))
        audit(AuditAction.PATIENT_ARCHIVE, AuditEntityType.PATIENT, patientId)
    }

    // ---- Care team (US-04) ------------------------------------------------------

    /** Who is on this patient's team (name and role only). */
    fun observeCareTeam(patientId: String): Flow<List<CareTeamMember>> = flow {
        requirePermission(Permission.CARE_TEAM_READ, patientId)
        emitAll(careTeamDao.observeMembers(patientId))
    }

    /**
     * Staff who could be added to this patient's team. Gated by CARE_TEAM_MANAGE
     * for this patient, so a Clinician only sees the list for their own patients.
     */
    suspend fun assignableStaff(patientId: String): List<CareTeamMember> {
        requirePermission(Permission.CARE_TEAM_MANAGE, patientId)
        return staffDao.findAssignable()
    }

    /** Admin, or a Clinician already on this patient's team. Only active care staff can be added. */
    suspend fun addToCareTeam(patientId: String, staffId: String) {
        requirePermission(Permission.CARE_TEAM_MANAGE, patientId)
        requireNotNull(patientDao.findById(patientId)) { "Patient not found" }
        val staff = staffDao.findById(staffId)
        require(staff != null && staff.status == StaffStatus.ACTIVE && staff.role in CARE_ROLES) {
            "Only active Clinicians, Nurses and HCAs can join a care team"
        }
        careTeamDao.insert(CareTeam(patientId, staffId))
        audit(AuditAction.CARE_TEAM_ADD, AuditEntityType.CARE_TEAM, AuditLogger.careTeamId(patientId, staffId))
    }

    /** Removes the assignment only; the staff member and patient records are untouched. */
    suspend fun removeFromCareTeam(patientId: String, staffId: String) {
        requirePermission(Permission.CARE_TEAM_MANAGE, patientId)
        careTeamDao.remove(patientId, staffId)
        audit(AuditAction.CARE_TEAM_REMOVE, AuditEntityType.CARE_TEAM, AuditLogger.careTeamId(patientId, staffId))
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

    private companion object {
        /** Roles that give care, and so can be on a care team. */
        val CARE_ROLES = setOf(Role.CLINICIAN, Role.NURSE, Role.HCA)
    }
}
