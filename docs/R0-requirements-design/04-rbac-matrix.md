# R0.4 Role-Based Access Control Matrix

Principles: **least privilege**, **need-to-know** (Caldicott Principle 4) and **separation of duties**. Enforced in the domain layer by a single `PolicyCheck.require(session, permission, patientId?, ownerStaffId?)` (changed in R2, see below); the UI only hides what the domain already denies.

**Key:** C = create, R = read, U = update, A = archive/disable (no hard delete anywhere), — = no access.
**Scope:** (T) = only patients on the user's care team. (O) = only appointments (and their visits) where the user is the assigned staff member.

| Resource | Administrator | Clinician (Doctor) | Nurse | Healthcare Assistant | Receptionist |
|---|---|---|---|---|---|
| Patient demographics and contact | R | R U (T) | R U (T) | R (T) | C R U A |
| Next of kin | R | R (T) | R (T) | R (T) | C R U |
| Care team assignment | C R U | R U (T) | R (T) | R (T) | R |
| Staff accounts | C R U A | R (O) | R (O) | R (O) | R (O) |
| Appointments | R | C R U (T) | C R U (T) | R (O) | C R U A |
| Visits (check-in/out, outcome) | R (time only)† | C R U (T) | C R U (T) | C R (O)‡ | R (time only) |
| Observations | — | C R (T) | C R (T) | C R (T) | — |
| Symptoms and care notes | — | C R U* (T) | C R U* (T) | R (T) | — |
| Care plan (incl. end-of-life preferences) | — | C R U* (T) | R (T) | R (T) | — |
| Audit log | R | — | — | — | — |

\* Update creates a new version; the original is kept (US-15).
† Changed in R2 from R. ‡ "C" covers both check-in and check-out of the HCA's own visit. Both notes are explained under "Changes in R2".

## Design decisions to justify in the report
1. **Administrator has no clinical access.** IT administration is not a care role; need-to-know outweighs convenience. The trade-off is that an Admin cannot help troubleshoot a care record.
2. **Receptionist can register but not see clinical data.** Separates the identity function from clinical content (MUC-02).
3. **HCA limited to observations.** Reflects scope of practice; HCAs do not author care plans.
4. **Care-team scoping (T).** Stops a clinician browsing patients they are not treating. Residual risk: no break-glass.
5. **No hard delete for anyone.** Preserves audit integrity and supports the duty of confidentiality after death.

## Permission enum (implementation preview)
```kotlin
enum class Role { ADMIN, CLINICIAN, NURSE, HCA, RECEPTIONIST }

enum class Permission {
    PATIENT_CREATE, PATIENT_READ, PATIENT_UPDATE, PATIENT_ARCHIVE,
    STAFF_MANAGE, APPOINTMENT_MANAGE, VISIT_RECORD,
    OBSERVATION_CREATE, CARE_NOTE_WRITE, CARE_RECORD_READ,
    CARE_PLAN_WRITE, CARE_PLAN_READ, AUDIT_READ,
    // Added in R2 (see below)
    NEXT_OF_KIN_UPDATE, CARE_TEAM_READ, CARE_TEAM_MANAGE,
    APPOINTMENT_READ, APPOINTMENT_CANCEL, VISIT_READ, VISIT_TIME_READ
}
```

## Changes in R2 (implementation)
The matrix table above is still the source of truth. These changes record how it maps to code, and the two places where the table itself changed. `PolicyCheckMatrixTest` checks every role and permission pair against this mapping.

| # | Change | Reason |
|---|---|---|
| 1 | `require` takes the session, not the role | Care-team (T) and own (O) checks need the user's staff ID, which a role does not carry. |
| 2 | Added `NEXT_OF_KIN_UPDATE` (Receptionist only) | Clinicians and Nurses may update demographics but only read next of kin, so the two updates need separate permissions. |
| 3 | Added `CARE_TEAM_READ` and `CARE_TEAM_MANAGE` | The "Care team assignment" row had no permission in the preview enum. |
| 4 | Added `APPOINTMENT_READ`: Admin all, Clinician and Nurse (T), HCA (O), Receptionist all | Admin and HCA may read appointments but not book them, so read and manage must be separate. |
| 5 | `APPOINTMENT_MANAGE` = book and reschedule (C U); added `APPOINTMENT_CANCEL` (Receptionist only) | Cancelling is the appointment form of archive (the "A"), which only the Receptionist has. Nothing is deleted: cancel is a status change. |
| 6 | Added `VISIT_READ` (full visit with outcome) and `VISIT_TIME_READ` (check-in and check-out times only) | Expresses "R (time only)" for the Receptionist. |
| 7 | **Admin visits: R → R (time only)** | Outcome notes are clinical free text. Showing them to Admin would contradict design decision 1 ("Administrator has no clinical access"). Admin still sees whether and when a visit happened. |
| 8 | **(O) defined:** the user is the appointment's assigned `staffId` | Being on the care team is not enough for an HCA: they record and read visits only for their own appointments. |
| 9 | HCA "C" on visits includes checking out | A visit is created at check-in and completed at check-out. Both are part of recording one's own visit, and the HCA has no general update right. |
| 10 | **Booking rule:** the booked staff member must be on the patient's care team. Checked in `AppointmentRepository` on book and reschedule; the form shows "This staff member is not on the patient's care team" under the staff field | Without it, a Receptionist (ALL scope) could book a Nurse for a patient the Nurse cannot open (T), so the Nurse could neither see nor record the visit. The rule keeps bookings consistent with need-to-know. An appointment whose staff member leaves the team later stays as it is; scope checks always use the team as it is now. |
