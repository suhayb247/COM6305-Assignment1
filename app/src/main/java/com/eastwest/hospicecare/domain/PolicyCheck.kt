package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.Permission.*
import com.eastwest.hospicecare.domain.Scope.*

/** The answer from [PolicyCheck.require]. */
sealed interface Decision {
    data object Allowed : Decision

    /** [reason] is generic on purpose: it never contains patient or staff data. */
    data class Denied(val reason: String) : Decision
}

/**
 * Thrown by repositories when PolicyCheck says no. An exception rather than a
 * return value means a caller cannot forget to check: if it ignores the denial,
 * the code after the call simply never runs (fail closed).
 */
class AccessDeniedException(reason: String) : SecurityException(reason)

/** Turns a Denied into an [AccessDeniedException]; does nothing for Allowed. */
fun Decision.orThrow() {
    if (this is Decision.Denied) throw AccessDeniedException(reason)
}

/**
 * The RBAC matrix (04-rbac-matrix.md, US-10, SR-05), in one place.
 *
 * Repositories call [require] before every read or write, so a hidden button, a
 * typed-in route or a direct call from a test cannot get round it. The UI only
 * uses [scopeFor] to HIDE what this class would refuse anyway.
 *
 * @param isOnCareTeam answers "is this staff member on this patient's care team?".
 *   It is a function, not the DAO itself, so PolicyCheck stays a plain domain class
 *   and tests can pass a simple lambda. AppContainer passes CareTeamDao::isMember.
 * @param onDenied called for every denial from [require], with the user's staff ID
 *   (null if nobody is logged in), the permission asked for and the patient, if
 *   any (US-18: "denied attempts are audited"). AppContainer passes
 *   AuditLogger::denied. A function for the same reason as [isOnCareTeam]; the
 *   default does nothing, for tests of the matrix alone.
 */
class PolicyCheck(
    private val isOnCareTeam: suspend (patientId: String, staffId: String) -> Boolean,
    private val onDenied: suspend (actorId: String?, permission: Permission, patientId: String?) -> Unit = { _, _, _ -> },
) {

    /**
     * Checks whether [session] may perform [permission].
     *
     * [patientId] is the patient the action is about. [ownerStaffId] is the staff
     * member assigned to the appointment the action is about (appointments and
     * visits only). Repositories pass both for an appointment, and each scope uses
     * the one it needs.
     *
     * - No session: Denied (nobody is logged in).
     * - Role has no grant: Denied.
     * - Scope ALL: Allowed.
     * - Neither id given: a role-level check, used for lists. It is Allowed, and the
     *   caller MUST then query only the rows that scope allows (the repositories do
     *   this using [scopeFor]).
     * - Scope CARE_TEAM: Allowed only if the user is on [patientId]'s care team.
     *   Without a patientId there is nothing to check, so Denied (fail closed).
     * - Scope OWN: Allowed only if [ownerStaffId] is the user. Being on the care
     *   team is not enough: an HCA records visits only for their own appointments.
     *
     * Every Denied is reported to [onDenied] (audited) before it is returned.
     */
    suspend fun require(
        session: Session?,
        permission: Permission,
        patientId: String? = null,
        ownerStaffId: String? = null,
    ): Decision {
        val decision = evaluate(session, permission, patientId, ownerStaffId)
        if (decision is Decision.Denied) onDenied(session?.staffId, permission, patientId)
        return decision
    }

    /**
     * The same answer as [require], but NOT audited. Only for deciding what to
     * DISPLAY (for example whether a clash may show the other patient's name),
     * never to guard an action: nobody attempted anything, so a "no" here is not
     * a denied access and must not fill the audit trail with false alarms.
     */
    suspend fun allows(
        session: Session?,
        permission: Permission,
        patientId: String? = null,
        ownerStaffId: String? = null,
    ): Boolean = evaluate(session, permission, patientId, ownerStaffId) is Decision.Allowed

    private suspend fun evaluate(
        session: Session?,
        permission: Permission,
        patientId: String?,
        ownerStaffId: String?,
    ): Decision {
        if (session == null) return deny("Not logged in")
        val scope = scopeFor(session.role, permission) ?: return deny("Role not permitted")
        if (scope == ALL) return Decision.Allowed
        if (patientId == null && ownerStaffId == null) return Decision.Allowed // list; caller scopes the query
        return when (scope) {
            CARE_TEAM ->
                if (patientId != null && isOnCareTeam(patientId, session.staffId)) Decision.Allowed
                else deny("Not on care team")
            OWN ->
                if (ownerStaffId == session.staffId) Decision.Allowed
                else deny("Not assigned to this appointment")
            ALL -> Decision.Allowed // handled above; listed so the `when` covers every scope
        }
    }

    /** The scope [role] has for [permission], or null for no access. Pure, so the UI can use it. */
    fun scopeFor(role: Role, permission: Permission): Scope? = GRANTS[role]?.get(permission)

    // The single place a denial is created. [require] audits it; [allows] does not.
    private fun deny(reason: String): Decision = Decision.Denied(reason)

    companion object {
        /**
         * The matrix, one role per block. Anything not listed is "—" (no access).
         * Rows that are read-only for a role grant just the READ permission.
         */
        val GRANTS: Map<Role, Map<Permission, Scope>> = mapOf(
            // IT administration, not a care role: no clinical access (design decision 1).
            Role.ADMIN to mapOf(
                PATIENT_READ to ALL,
                CARE_TEAM_READ to ALL,
                CARE_TEAM_MANAGE to ALL,
                STAFF_MANAGE to ALL,
                AUDIT_READ to ALL,
                APPOINTMENT_READ to ALL,
                // Matrix says "R" for visits; times only, because outcome notes are
                // clinical free text (design decision 1). See 04-rbac-matrix.md.
                VISIT_TIME_READ to ALL,
            ),
            Role.CLINICIAN to mapOf(
                PATIENT_READ to CARE_TEAM,
                PATIENT_UPDATE to CARE_TEAM,
                CARE_TEAM_READ to CARE_TEAM,
                CARE_TEAM_MANAGE to CARE_TEAM,
                APPOINTMENT_READ to CARE_TEAM,
                APPOINTMENT_MANAGE to CARE_TEAM,
                VISIT_READ to CARE_TEAM,
                VISIT_RECORD to CARE_TEAM,
                OBSERVATION_CREATE to CARE_TEAM,
                CARE_NOTE_WRITE to CARE_TEAM,
                CARE_RECORD_READ to CARE_TEAM,
                CARE_PLAN_WRITE to CARE_TEAM,
                CARE_PLAN_READ to CARE_TEAM,
            ),
            Role.NURSE to mapOf(
                PATIENT_READ to CARE_TEAM,
                PATIENT_UPDATE to CARE_TEAM,
                CARE_TEAM_READ to CARE_TEAM,
                APPOINTMENT_READ to CARE_TEAM,
                APPOINTMENT_MANAGE to CARE_TEAM,
                VISIT_READ to CARE_TEAM,
                VISIT_RECORD to CARE_TEAM,
                OBSERVATION_CREATE to CARE_TEAM,
                CARE_NOTE_WRITE to CARE_TEAM,
                CARE_RECORD_READ to CARE_TEAM,
                CARE_PLAN_READ to CARE_TEAM,
            ),
            // Scope of practice: observations only, no care-plan authoring (design decision 3).
            Role.HCA to mapOf(
                PATIENT_READ to CARE_TEAM,
                CARE_TEAM_READ to CARE_TEAM,
                // (O): only appointments where the HCA is the assigned staff member.
                APPOINTMENT_READ to OWN,
                VISIT_READ to OWN,
                VISIT_RECORD to OWN,
                OBSERVATION_CREATE to CARE_TEAM,
                CARE_RECORD_READ to CARE_TEAM,
                CARE_PLAN_READ to CARE_TEAM,
            ),
            // Identity and scheduling, never clinical content (design decision 2, MUC-02).
            Role.RECEPTIONIST to mapOf(
                PATIENT_CREATE to ALL,
                PATIENT_READ to ALL,
                PATIENT_UPDATE to ALL,
                PATIENT_ARCHIVE to ALL,
                NEXT_OF_KIN_UPDATE to ALL,
                CARE_TEAM_READ to ALL,
                APPOINTMENT_READ to ALL,
                APPOINTMENT_MANAGE to ALL,
                APPOINTMENT_CANCEL to ALL,
                VISIT_TIME_READ to ALL, // "R (time only)": never the outcome notes
            ),
        )
    }
}
