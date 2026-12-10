package com.eastwest.hospicecare.domain

/**
 * Every action PolicyCheck can allow or deny (04-rbac-matrix.md).
 *
 * The first block is the enum from the R0 "implementation preview". The rest were
 * added because the matrix has rows or cells the preview could not express:
 *  - NEXT_OF_KIN_UPDATE: Clinicians and Nurses may update demographics but only
 *    READ next of kin, so "update patient" and "update next of kin" must differ.
 *  - CARE_TEAM_READ / CARE_TEAM_MANAGE: the "Care team assignment" row.
 *  - APPOINTMENT_READ: Admin and HCA may read appointments but not book them.
 *  - APPOINTMENT_CANCEL: the "A" in the Receptionist's appointments cell; nobody
 *    else may cancel. (APPOINTMENT_MANAGE is C and U: book and reschedule.)
 *  - VISIT_READ: full visit, including the outcome notes.
 *  - VISIT_TIME_READ: check-in and check-out times only, outcome hidden
 *    (Receptionist "R (time only)", and Admin; see 04-rbac-matrix.md).
 */
enum class Permission {
    PATIENT_CREATE, PATIENT_READ, PATIENT_UPDATE, PATIENT_ARCHIVE,
    STAFF_MANAGE, APPOINTMENT_MANAGE, VISIT_RECORD,
    OBSERVATION_CREATE, CARE_NOTE_WRITE, CARE_RECORD_READ,
    CARE_PLAN_WRITE, CARE_PLAN_READ, AUDIT_READ,

    NEXT_OF_KIN_UPDATE, CARE_TEAM_READ, CARE_TEAM_MANAGE,
    APPOINTMENT_READ, APPOINTMENT_CANCEL, VISIT_READ, VISIT_TIME_READ,
}

/**
 * How far a granted permission reaches (the "Scope" key in the matrix).
 *  - ALL: every patient.
 *  - CARE_TEAM: (T) only patients whose care team includes the user (need-to-know).
 *  - OWN: (O) only appointments (and their visits) where the user is the
 *    assigned staff member.
 */
enum class Scope { ALL, CARE_TEAM, OWN }
