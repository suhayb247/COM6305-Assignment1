# R0.2 User Stories, Acceptance Criteria and Misuse Cases

Format: *As a [role], I want [goal] so that [benefit].* Acceptance criteria use Given/When/Then so each one can be turned directly into a test case.
Each story becomes a GitHub Issue with the matching release milestone.

---

## User stories

### Authentication and session (R1–R2)

**US-01: Log in** (FR-03, SR-01) · Must · R1
As a staff member, I want to log in with my work username and password so that only I can access my permitted functions.
- Given an active account, when I enter correct credentials, then I reach the home screen for my role.
- Given wrong credentials, when I submit, then I see "Username or password incorrect" (same message for unknown username).
- Passwords are never displayed, logged or stored in plaintext (verified by code review and Logcat inspection).

**US-02: Lock out repeated failures** (SR-03) · Must · R1
As the hospice, I want accounts locked after repeated failed logins so that passwords cannot be brute-forced.
- Given 5 consecutive failed attempts, then the account is locked for 15 minutes and the event is audited.
- Given a locked account, correct credentials are rejected until the lock expires.

**US-07: Session timeout and logout** (SR-04) · Must · R2
As a nurse sharing a ward device, I want the app to lock after inactivity so that the next person cannot see my patients.
- Given 5 minutes of no interaction, then the app returns to the lock screen and in-memory data is cleared.
- Given I tap Logout, then the session ends and Back does not return to patient data.

### Patients (R1)

**US-03: Register a patient** (FR-01) · Must · R1
As a receptionist, I want to register a new patient with identifiers, contact details, next of kin and referral/admission dates so that care can begin.
- Given valid data, when I save, then the patient appears in the list with a generated hospice ID.
- Given a duplicate hospice/NHS-format number, then saving is blocked with a clear message.

**US-04: View patients on a need-to-know basis** (FR-01, FR-03) · Must · R1/R2
As a nurse, I want to see only patients assigned to my care team so that I don't access records I don't need.
- Given I am a Nurse, Clinician or HCA, then the patient list shows only patients where I am on the care team.
- Given I am a Receptionist, then I see demographics for all patients but no clinical tabs.

**US-05: Update or archive a patient** (FR-01, LR-07) · Must · R1
As a receptionist, I want to update contact and next-of-kin details and archive discharged or deceased patients so that records stay accurate without being deleted.
- Archived patients are hidden from default lists but retained; there is no hard delete.

**US-06: Input validation** (FR-06, SR-09) · Must · R1
As the hospice, I want all inputs validated so that bad or malicious data cannot be stored.
- Names: 1–50 letters, spaces, hyphens and apostrophes only. Phone: UK format. Email: RFC-style pattern. Dates: admission ≥ referral and not in the future. NHS-format number: 10 digits passing the modulus 11 check (synthetic values only).
- Invalid fields show inline errors; the Save button stays disabled until the form is valid.

### Staff and RBAC (R2)

**US-08: Create staff accounts** (FR-02) · Must · R2
As an Administrator, I want to create staff accounts with a unique ID, work email/username and role so that each person has the right access.
- Usernames are unique (case-insensitive); the initial password must meet SR-02; created/updated timestamps are recorded.

**US-09: Disable an account** (FR-02, OR-03) · Must · R2
As an Administrator, I want to disable a leaver's account immediately so that they lose access.
- A disabled user cannot log in; the action is audited; the account is never deleted (audit integrity).
- An Admin cannot disable their own account (prevents lockout of the last admin).

**US-10: Enforce role permissions** (FR-03, SR-05) · Must · R2
As the Caldicott Guardian, I want every action checked against the RBAC matrix so that staff act only within their responsibilities.
- A Receptionist cannot open care records, even by navigating directly to the route or calling the repository.
- Denied attempts are audited.

### Appointments and visits (R2)

**US-11: Book an appointment** (FR-04) · Must · R2
As a receptionist, I want to book an appointment for a patient with a staff member so that visits are coordinated.
- Required fields: patient, staff, start, end (end > start), type, location.

**US-12: Detect scheduling conflicts** (FR-04) · Must · R2
As a receptionist, I want to be warned of double-bookings so that staff and patients aren't scheduled twice.
- Given an existing non-cancelled booking for the same staff member **or** patient where `newStart < existingEnd AND newEnd > existingStart`, then saving is blocked and the clashing booking is shown.
- Back-to-back bookings (end = next start) are allowed.

**US-13: Record a visit** (FR-04) · Must · R2
As a nurse, I want to check in and out of a home visit so that there's a record of care delivered.
- Check-out time must be after check-in; the visit links to its appointment.

### Care records (R3)

**US-14: Record observations and symptoms** (FR-05) · Must · R3
As a nurse or HCA, I want to record observations (for example, pain score 0–10, breathing, nutrition) for my assigned patients so that changes are tracked.
- An HCA can add observations only; a Nurse or Clinician can add observations, symptoms and notes.

**US-15: Amend a care note without losing history** (FR-05, integrity) · Must · R3
As a clinician, I want amendments to create a new version linked to the original so that the clinical record cannot be silently altered.
- Editing creates a new version with author and timestamp; earlier versions remain viewable.

**US-16: Manage the care plan** (FR-05, ER-01) · Must · R3
As a clinician, I want to create and update the care plan, including preferences for end-of-life care, so that the team follows agreed goals.
- Only Clinicians can edit the plan; Nurses and HCAs can read it; Receptionists and Admins cannot see it.

### Security assurance (R2–R4)

**US-17: Encrypted storage** (FR-07, SR-06) · Must · R3
As the hospice, I want the database unreadable if the device or app files are extracted so that a lost device is not a data breach.
- Pulling the `.db` file from a rooted emulator and opening it with sqlite3 fails ("file is not a database").

**US-18: View the audit trail** (FR-09, SR-18) · Must · R2/R3
As an Administrator, I want to view who did what and when so that misuse can be investigated.
- Entries record actor, action, entity type/ID, outcome and timestamp, with no clinical text. There is no edit or delete function.

**US-19: Biometric unlock** (FR-10) · Should · R3
As a nurse, I want to unlock with my fingerprint after a timeout so that I re-authenticate quickly.
- Uses BiometricPrompt with `BIOMETRIC_STRONG` bound to a Keystore key; falls back to password; full password is required after app restart.

**US-20: Cloud investigation** (FR-08) · Should · R4
As the product owner, I want a documented evaluation of cloud options so that future sync is chosen lawfully.

---

## Misuse cases

| ID | Misuser | Misuse goal | Threatens | Mitigation (requirement) | Verified by |
|---|---|---|---|---|---|
| MUC-01 | External attacker with a stolen device | Extract the database and read patient records | US-17 | SR-06 SQLCipher + Keystore; SR-11 no backups | Pull DB via adb on rooted emulator |
| MUC-02 | Curious receptionist (insider) | Read care notes of a patient they know personally | US-10, US-16 | SR-05 repository-level RBAC; audit of denials | Unit test + manual attempt |
| MUC-03 | Attacker guessing passwords | Brute-force a clinician account | US-01 | SR-02, SR-03 lockout | Automated test: 6 failed attempts |
| MUC-04 | Malicious or careless user | Inject SQL or script via a form field (for example `' OR 1=1 --`) | US-06 | SR-08 parameterised DAOs; SR-09 validation | Black-box input tests |
| MUC-05 | Next person on a shared device | Open the previous user's session | US-07 | SR-04 timeout; FLAG_SECURE | Manual timed test |
| MUC-06 | Reverse engineer | Decompile APK to find secrets or bypass checks | US-10 | No hard-coded secrets; SR-15 R8; SR-16 root/debug detection | MobSF + jadx review |
| MUC-07 | Malicious app on the same device | Invoke exported components to read data | US-04 | SR-13 no exported components | drozer `app.package.attacksurface` |
| MUC-08 | Clinician covering tracks | Edit or delete an earlier care note | US-15, US-18 | Versioned notes; append-only audit | Unit test: no delete path |
