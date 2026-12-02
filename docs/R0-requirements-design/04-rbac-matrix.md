# R0.4 Role-Based Access Control Matrix

Principles: **least privilege**, **need-to-know** (Caldicott Principle 4) and **separation of duties**. Enforced in the domain layer by a single `PolicyCheck.require(role, permission, patientId?)`; the UI only hides what the domain already denies.

**Key:** C = create, R = read, U = update, A = archive/disable (no hard delete anywhere), — = no access.
**Scope:** (T) = only patients on the user's care team. (O) = only own records/appointments.

| Resource | Administrator | Clinician (Doctor) | Nurse | Healthcare Assistant | Receptionist |
|---|---|---|---|---|---|
| Patient demographics and contact | R | R U (T) | R U (T) | R (T) | C R U A |
| Next of kin | R | R (T) | R (T) | R (T) | C R U |
| Care team assignment | C R U | R U (T) | R (T) | R (T) | R |
| Staff accounts | C R U A | R (O) | R (O) | R (O) | R (O) |
| Appointments | R | C R U (T) | C R U (T) | R (O) | C R U A |
| Visits (check-in/out, outcome) | R | C R U (T) | C R U (T) | C R (O) | R (time only) |
| Observations | — | C R (T) | C R (T) | C R (T) | — |
| Symptoms and care notes | — | C R U* (T) | C R U* (T) | R (T) | — |
| Care plan (incl. end-of-life preferences) | — | C R U* (T) | R (T) | R (T) | — |
| Audit log | R | — | — | — | — |

\* Update creates a new version; the original is kept (US-15).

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
    CARE_PLAN_WRITE, CARE_PLAN_READ, AUDIT_READ
}
```
