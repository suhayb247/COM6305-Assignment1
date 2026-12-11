package com.eastwest.hospicecare.data

import android.database.sqlite.SQLiteConstraintException
import com.eastwest.hospicecare.audit.AuditAction
import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.data.dao.CareRecordDao
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.CareRecord
import com.eastwest.hospicecare.data.entity.CareRecordRow
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.CarePlanInput
import com.eastwest.hospicecare.domain.CareRecordRules
import com.eastwest.hospicecare.domain.ObservationInput
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.ValidationResult
import com.eastwest.hospicecare.domain.orThrow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import java.time.Clock
import java.util.UUID

sealed interface CareRecordResult {
    /** [recordId] is the ID of the version just written. */
    data class Saved(val recordId: String) : CareRecordResult

    /** Nothing was written; [message] is safe to show (it never repeats the content). */
    data class Rejected(val message: String) : CareRecordResult
}

/**
 * The only way the UI reads or writes care records (US-14, US-15, US-16).
 *
 * RBAC (US-10, SR-05, 04-rbac-matrix.md). Every public function calls PolicyCheck
 * before touching the table, with the patient the record belongs to, so (T)
 * care-team scope always applies:
 *
 * | Action                         | Permission         | Who                    |
 * |--------------------------------|--------------------|------------------------|
 * | read timeline, history         | CARE_RECORD_READ   | Clinician, Nurse, HCA  |
 * | add observation                | OBSERVATION_CREATE | Clinician, Nurse, HCA  |
 * | add or amend symptom / note    | CARE_NOTE_WRITE    | Clinician, Nurse       |
 * | read care plan, its history    | CARE_PLAN_READ     | Clinician, Nurse, HCA  |
 * | write care plan (new version)  | CARE_PLAN_WRITE    | Clinician              |
 *
 * Receptionist and Admin have none of these, so every call here throws
 * AccessDeniedException for them (design decisions 1 and 2, MUC-02). PolicyCheck
 * audits each denial. A record ID that does not exist gets the same
 * AccessDenied as a forbidden one, so IDs cannot be probed.
 *
 * Versioning (US-15): nothing here updates or deletes a row; CareRecordDao has no
 * way to. An amendment inserts a new row (version + 1, supersedesId = the
 * version it replaces), written by the current user at the current time. Only
 * the latest version can be amended, so the history stays a single line.
 * Observations are not amendable: the matrix gives them C R only, so a
 * correction is a new observation.
 *
 * Audit (US-18): one row per saved version with the new version's ID only, never
 * the content (CARE_RECORD_CREATE, CARE_RECORD_AMEND, CARE_PLAN_UPDATE). Reads are
 * not audited, the same as patient reads.
 */
class CareRecordRepository(
    private val dao: CareRecordDao,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    private val clock: Clock,
    private val auditLogger: AuditLogger,
) {

    private val session get() = sessionManager.current.value

    private suspend fun requirePermission(permission: Permission, patientId: String) =
        policy.require(session, permission, patientId).orThrow()

    private suspend fun load(recordId: String): CareRecord =
        dao.findById(recordId) ?: throw AccessDeniedException("Not permitted")

    /** Which permission writes (creates or amends) each type. */
    private fun writePermission(type: CareRecordType) = when (type) {
        CareRecordType.OBSERVATION -> Permission.OBSERVATION_CREATE
        CareRecordType.SYMPTOM, CareRecordType.NOTE -> Permission.CARE_NOTE_WRITE
        CareRecordType.CARE_PLAN -> Permission.CARE_PLAN_WRITE
    }

    /** Which permission reads each type: the plan has its own row in the matrix. */
    private fun readPermission(type: CareRecordType) =
        if (type == CareRecordType.CARE_PLAN) Permission.CARE_PLAN_READ else Permission.CARE_RECORD_READ

    // ---- Reading --------------------------------------------------------------------

    /**
     * The timeline: the latest version of each observation, symptom and note,
     * newest first. [type] null = all three. The check runs when the screen starts
     * collecting, for whoever is logged in then.
     */
    fun observeTimeline(patientId: String, type: CareRecordType? = null): Flow<List<CareRecordRow>> = flow {
        requirePermission(Permission.CARE_RECORD_READ, patientId)
        require(type != CareRecordType.CARE_PLAN) { "the care plan is read with getCarePlan" }
        emitAll(dao.observeTimeline(patientId, type))
    }

    /** One version, for the amend form. */
    suspend fun getRecord(recordId: String): CareRecordRow? {
        val record = load(recordId)
        requirePermission(readPermission(record.type), record.patientId)
        return dao.findRow(recordId)
    }

    /**
     * Every version of the record [recordId] belongs to, oldest first (version 1,
     * 2, 3 ...), each with its own author and time. Works from any version: it
     * first follows the chain forward to the latest, then back to version 1.
     */
    suspend fun history(recordId: String): List<CareRecordRow> {
        val record = load(recordId)
        requirePermission(readPermission(record.type), record.patientId)
        var latestId = recordId
        while (true) {
            latestId = dao.findSuccessorId(latestId) ?: break // no successor: this is the latest
        }
        // Walk back from the latest: each version points at the one it replaced.
        val newestFirst = mutableListOf<CareRecordRow>()
        var row = dao.findRow(latestId)
        while (row != null) {
            newestFirst += row
            row = row.supersedesId?.let { dao.findRow(it) }
        }
        return newestFirst.reversed()
    }

    /** The current care plan (its latest version), or null if no plan has been written yet. */
    suspend fun getCarePlan(patientId: String): CareRecordRow? {
        requirePermission(Permission.CARE_PLAN_READ, patientId)
        return dao.findCurrentCarePlan(patientId)
    }

    // ---- Writing ----------------------------------------------------------------------

    /** US-14: a new observation. HCA, Nurse and Clinician on the patient's team. */
    suspend fun addObservation(patientId: String, input: ObservationInput): CareRecordResult {
        requirePermission(Permission.OBSERVATION_CREATE, patientId)
        rejectIfInvalid(CareRecordRules.validateObservation(input))?.let { return it }
        return insertFirstVersion(
            patientId, CareRecordType.OBSERVATION, CareRecordRules.observationContent(input), input.painScore,
        )
    }

    /** US-14: a new symptom or care note. Nurse and Clinician on the patient's team. */
    suspend fun addEntry(patientId: String, type: CareRecordType, text: String): CareRecordResult {
        require(type == CareRecordType.SYMPTOM || type == CareRecordType.NOTE) { "addEntry is for symptoms and notes" }
        requirePermission(Permission.CARE_NOTE_WRITE, patientId)
        val content = text.trim()
        rejectIfInvalid(CareRecordRules.validateContent(content))?.let { return it }
        return insertFirstVersion(patientId, type, content, painScore = null)
    }

    /**
     * US-15: amends a symptom or note by adding a new version. [recordId] must be
     * the latest version; the original row is not touched.
     */
    suspend fun amendEntry(recordId: String, text: String): CareRecordResult {
        val previous = load(recordId)
        requirePermission(writePermission(previous.type), previous.patientId)
        when (previous.type) {
            CareRecordType.OBSERVATION ->
                return CareRecordResult.Rejected("Observations cannot be amended. Record a new observation instead.")
            CareRecordType.CARE_PLAN -> return CareRecordResult.Rejected("Edit the care plan from the care plan screen")
            CareRecordType.SYMPTOM, CareRecordType.NOTE -> Unit
        }
        val content = text.trim()
        rejectIfInvalid(CareRecordRules.validateContent(content))?.let { return it }
        return insertNextVersion(previous, content, AuditAction.CARE_RECORD_AMEND)
    }

    /**
     * US-16: saves the care plan as a new version. Clinicians on the team only.
     *
     * [basedOnId] is the version the clinician opened (null if there was no plan).
     * If someone else has saved a newer version since, nothing is written and the
     * user is asked to reload, so one clinician never silently overwrites
     * another's changes.
     */
    suspend fun saveCarePlan(patientId: String, input: CarePlanInput, basedOnId: String?): CareRecordResult {
        requirePermission(Permission.CARE_PLAN_WRITE, patientId)
        rejectIfInvalid(CareRecordRules.validateCarePlan(input))?.let { return it }
        val content = CareRecordRules.carePlanContent(input)
        val current = dao.findCurrentCarePlan(patientId)
        if (current?.id != basedOnId) return CareRecordResult.Rejected(CHANGED_ELSEWHERE)
        return if (current == null) {
            insertFirstVersion(patientId, CareRecordType.CARE_PLAN, content, painScore = null)
        } else {
            insertNextVersion(load(current.id), content, AuditAction.CARE_PLAN_UPDATE)
        }
    }

    // ---- Helpers ----------------------------------------------------------------------

    private fun rejectIfInvalid(result: ValidationResult): CareRecordResult.Rejected? =
        (result as? ValidationResult.Invalid)?.let { CareRecordResult.Rejected(it.message) }

    private fun newRow(patientId: String, type: CareRecordType, content: String, painScore: Int?, previous: CareRecord?) =
        CareRecord(
            id = UUID.randomUUID().toString(),
            patientId = patientId,
            authorId = requireNotNull(session).staffId, // PolicyCheck has already refused a null session
            type = type,
            content = content,
            painScore = painScore,
            version = (previous?.version ?: 0) + 1,
            supersedesId = previous?.id,
            createdAt = clock.millis(),
        )

    private suspend fun insertFirstVersion(
        patientId: String,
        type: CareRecordType,
        content: String,
        painScore: Int?,
    ): CareRecordResult {
        val record = newRow(patientId, type, content, painScore, previous = null)
        dao.insert(record)
        val action = if (type == CareRecordType.CARE_PLAN) AuditAction.CARE_PLAN_UPDATE else AuditAction.CARE_RECORD_CREATE
        audit(action, record.id)
        return CareRecordResult.Saved(record.id)
    }

    /** Patient and type are copied from [previous]: an amendment cannot move a record or change its kind. */
    private suspend fun insertNextVersion(previous: CareRecord, content: String, action: AuditAction): CareRecordResult {
        val record = newRow(previous.patientId, previous.type, content, previous.painScore, previous)
        val inserted = try {
            dao.insertAmendment(record)
        } catch (e: SQLiteConstraintException) {
            false // backstop: the unique supersedesId index caught a simultaneous amendment
        }
        if (!inserted) return CareRecordResult.Rejected(CHANGED_ELSEWHERE)
        audit(action, record.id)
        return CareRecordResult.Saved(record.id)
    }

    private suspend fun audit(action: AuditAction, recordId: String) =
        auditLogger.record(session?.staffId, action, entityType = AuditEntityType.CARE_RECORD, entityId = recordId)

    private companion object {
        const val CHANGED_ELSEWHERE = "Someone else has just changed this record. Go back and open it again."
    }
}
