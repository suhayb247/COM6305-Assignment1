package com.eastwest.hospicecare.audit

/**
 * Every event the audit trail records (US-18, FR-09). The name is what goes in
 * AUDIT_LOG.action. Refused accesses are recorded under the Permission name
 * instead (e.g. "PATIENT_READ"), so the row says what was attempted.
 *
 * An enum, not a String, so a caller cannot put free text (and so possibly patient
 * data) into the action column.
 */
enum class AuditAction {
    // Authentication and session (US-01, US-02, US-07)
    LOGIN,
    /** The 5th failed attempt in a row, which locks the account for 15 minutes (US-02). */
    LOGIN_LOCKOUT,
    LOGOUT,
    SESSION_TIMEOUT,

    // Staff accounts (US-08, US-09)
    STAFF_CREATE,
    STAFF_DISABLE,
    STAFF_ENABLE,

    // Patients and care teams (US-03, US-04, US-05)
    PATIENT_CREATE,
    PATIENT_UPDATE,
    PATIENT_ARCHIVE,
    CARE_TEAM_ADD,
    CARE_TEAM_REMOVE,

    // Appointments and visits (US-11, US-13)
    APPOINTMENT_BOOK,
    APPOINTMENT_RESCHEDULE,
    APPOINTMENT_CANCEL,
    VISIT_CHECK_IN,
    VISIT_CHECK_OUT,
}
