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
 */
class PolicyCheck(
    private val isOnCareTeam: suspend (patientId: String, staffId: String) -> Boolean,
) {

    /**
     * Checks whether [session] may perform [permission].
     *
     * - No session: Denied (nobody is logged in).
     * - Role has no grant: Denied.
     * - Scope ALL: Allowed.
     * - Scope CARE_TEAM with a [patientId]: Allowed only if the user is on that
     *   patient's care team.
     * - Scope CARE_TEAM or OWN with no [patientId]: a role-level check, used for
     *   lists. It is Allowed, and the caller MUST then query only the user's own
     *   patients (the repository does this using [scopeFor]).
     * - Scope OWN with a [patientId]: Denied for now (fail closed). "Own" means own
     *   appointments, which arrive with US-11/US-13; until then nothing can prove it.
     */
    suspend fun require(session: Session?, permission: Permission, patientId: String? = null): Decision {
        if (session == null) return deny("Not logged in")
        val scope = scopeFor(session.role, permission) ?: return deny("Role not permitted")
        return when {
            scope == ALL -> Decision.Allowed
            patientId == null -> Decision.Allowed // role-level check; caller scopes the query
            scope == CARE_TEAM && isOnCareTeam(patientId, session.staffId) -> Decision.Allowed
            scope == CARE_TEAM -> deny("Not on care team")
            else -> deny("Ownership cannot be checked yet")
        }
    }

    /** The scope [role] has for [permission], or null for no access. Pure, so the UI can use it. */
    fun scopeFor(role: Role, permission: Permission): Scope? = GRANTS[role]?.get(permission)

    // The single place a denial is created, so US-18 can audit every one of them here.
    // TODO(US-18): record the denied attempt in the audit log (no clinical content).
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
            ),
            Role.CLINICIAN to mapOf(
                PATIENT_READ to CARE_TEAM,
                PATIENT_UPDATE to CARE_TEAM,
                CARE_TEAM_READ to CARE_TEAM,
                CARE_TEAM_MANAGE to CARE_TEAM,
                APPOINTMENT_MANAGE to CARE_TEAM,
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
                APPOINTMENT_MANAGE to CARE_TEAM,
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
                APPOINTMENT_MANAGE to ALL,
            ),
        )
    }
}
