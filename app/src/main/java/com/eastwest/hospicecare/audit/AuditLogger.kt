package com.eastwest.hospicecare.audit

import com.eastwest.hospicecare.data.dao.AuditLogDao
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.AuditLog
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.security.IntegrityIssue
import java.time.Clock

/**
 * Writes the audit trail (US-18, FR-09, SR-18). Append-only: it can only add rows.
 *
 * What a row may contain is decided by the parameter TYPES, not by each caller
 * remembering the rule: the action is an enum, the entity type is an enum, and
 * the two strings are IDs (staff, patient, appointment, visit: UUIDs). There is
 * no parameter that could carry a name, phone number, NHS number, password or
 * clinical text. AuditPrivacyTest checks the rows that real actions write.
 *
 * Callers record an action AFTER it has succeeded, so a row with SUCCESS means
 * the change really happened. A refused action is recorded by PolicyCheck
 * through [denied] before the exception is thrown.
 *
 * Nothing here writes to Logcat (SR-10).
 */
class AuditLogger(
    private val dao: AuditLogDao,
    private val clock: Clock,
) {

    suspend fun record(
        actorId: String?,
        action: AuditAction,
        outcome: AuditOutcome = AuditOutcome.SUCCESS,
        entityType: AuditEntityType? = null,
        entityId: String? = null,
    ) = write(actorId, action.name, outcome, entityType, entityId)

    /**
     * A refused access (PolicyCheck said no). The action is the permission that
     * was asked for, e.g. "CARE_RECORD_READ", and the entity is the patient it was
     * about, if any. [actorId] is null when nobody was logged in.
     */
    suspend fun denied(actorId: String?, permission: Permission, patientId: String?) = write(
        actorId = actorId,
        action = permission.name,
        outcome = AuditOutcome.DENIED,
        entityType = patientId?.let { AuditEntityType.PATIENT },
        entityId = patientId,
    )

    /**
     * SR-16: device integrity checks failed at app start. Nobody is logged in yet, so
     * there is no actor. The entity is the list of failed checks as enum codes in a
     * fixed order (e.g. "ROOTED,EMULATOR"): codes only, nothing about any person.
     */
    suspend fun integrityWarning(issues: Set<IntegrityIssue>) = write(
        actorId = null,
        action = AuditAction.INTEGRITY_WARNING.name,
        outcome = AuditOutcome.FAILED,
        entityType = AuditEntityType.DEVICE,
        entityId = issues.sortedBy { it.ordinal }.joinToString(",") { it.name },
    )

    private suspend fun write(
        actorId: String?,
        action: String,
        outcome: AuditOutcome,
        entityType: AuditEntityType?,
        entityId: String?,
    ) {
        dao.insert(
            AuditLog(
                timestamp = clock.millis(),
                actorId = actorId,
                action = action,
                entityType = entityType,
                entityId = entityId,
                outcome = outcome,
            ),
        )
    }

    companion object {
        /** The entity ID for a care-team link, which has a two-part key: "patientId/staffId". */
        fun careTeamId(patientId: String, staffId: String) = "$patientId/$staffId"
    }
}
