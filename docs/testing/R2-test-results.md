# R2 Test Results: Appointments and Core Security

## Test run

| Item | Value |
|---|---|
| Date | 10 December 2026, 23:47 GMT (unit tests) |
| Commit | `6073bdfd536da82f6adbc5c5f1a7e67585bd0864` (`main` after PR #28) |
| Unit test command | `./gradlew :app:testDebugUnitTest --rerun-tasks` |
| Instrumented test command | `./gradlew connectedDebugAndroidTest` (run separately on the same code; evidence `docs/evidence/R2/08-instrumented-tests-passed.png`) |
| Environment | Windows 11, OpenJDK 25.0.4.1, Gradle 9.6.0. Unit tests on the JVM; instrumented tests on a Pixel 8 emulator (AVD), Android 14 |
| Result | **BUILD SUCCESSFUL** for both commands |
| Unit test totals | **416 tests: 416 passed, 0 failed, 0 errors, 0 skipped** (28 classes) |
| Instrumented test totals | **10 tests: 10 passed** (2 classes) |
| **Overall** | **426 tests, all passed** |
| HTML reports | `app/build/reports/tests/testDebugUnitTest/index.html`, `app/build/reports/androidTests/connected/debug/index.html` |

`PolicyCheckMatrixTest` is parameterised: its 2 test methods run as 200 cases, one per role, permission and scope combination. Without it the suite has 216 tests.

All test data is synthetic, as in R1.

## Traceability

### Unit tests (JVM)

| Test class | Tests | User stories / requirements covered | White-box or black-box |
|---|---|---|---|
| `domain.PolicyCheckMatrixTest` | 200 | US-10; FR-03, SR-05; T11, T15; MUC-02 | White-box. Every role × permission pair checked against the RBAC matrix (`04-rbac-matrix.md`), including the R2 changes |
| `domain.PolicyCheckTest` | 10 | US-10, US-13; SR-05 | White-box. No session denied; care-team (T) in vs out of team; own (O) vs another staff member's appointment; O with no owner fails closed; Receptionist cannot read care data |
| `data.PatientRepositoryRbacTest` | 13 | US-04, US-10; FR-03, SR-05; T11, T15; MUC-02 | White-box. Repository refuses out-of-team reads and Receptionist clinical access even if the UI is bypassed |
| `data.StaffRepositoryTest` | 11 | US-08, US-09; FR-02, SR-02 | White-box. Duplicate username, password policy on create, Admin cannot disable self, disabled account cannot log in |
| `data.AppointmentRepositoryRbacTest` | 18 | US-11, US-12; FR-03, FR-04, SR-05 | White-box. Who may book, read and cancel; booked staff must be on the care team (on book and reschedule); clash refused |
| `data.VisitRepositoryTest` | 7 | US-13; FR-04, SR-05 | White-box. HCA checks in and out of own visits only; check-out only after check-in; Receptionist and Admin see times only |
| `domain.ConflictCheckerTest` | 15 | US-12; FR-04 | White-box. Overlap cases (inside, across, identical), back-to-back allowed, cancelled ignored, editing ignores its own row |
| `domain.AppointmentRulesTest` | 6 | US-11, US-12; FR-04, FR-06, SR-09 | White-box. End after start, past start, staff must be an active care role, check-out after check-in, location and outcome rules, time parsing |
| `domain.SessionTimeoutTest` | 8 | US-07; SR-04; T02; MUC-05 | White-box. Virtual clock: fires at 5:00 not 4:59; interaction resets the timer; a touch after the deadline does not revive the session; timeout audited once and notice shown once |
| `audit.AuditActionsTest` | 7 | US-18; FR-09; T06. Actions from US-03, US-04, US-05, US-08, US-09, US-11, US-13 | White-box. Staff, patient, care-team, booking and visit actions each write one audit row |
| `audit.AuditDenialTest` | 6 | US-18, US-10; FR-09, SR-05; T06; MUC-02 | White-box. Every `PolicyCheck` denial is audited as `DENIED` |
| `audit.LoginAuditTest` | 7 | US-18, US-01, US-02; FR-09, SR-03; T01, T06 | White-box. Login success, failure, lockout and first-run setup audited |
| `audit.AuditLogDaoAppendOnlyTest` | 2 | US-18; SR-18; MUC-08 | White-box. Every DAO method is an insert or a read; the source has no `@Update`, `@Delete` or replace (append-only) |
| `audit.AuditPrivacyTest` | 1 | US-18; SR-18, SR-10; T09 | White-box. Runs the audited actions, then checks every audit row holds only IDs and codes (no personal or clinical data) |
| `ui.AuditLogViewerTest` | 7 | US-18; FR-09, SR-05 | White-box. Admin reads newest first and filters by action and user; every other role refused at repository level and the attempt audited; button shown only to Admin |
| `ui.AppointmentFormViewModelTest` | 4 | US-11, US-12; FR-04, FR-06 | White-box. HCA sees no access to booking; clash shown and nothing saved; end-before-start inline error; "not on the patient's care team" error under the staff field |
| `ui.AppointmentDetailViewModelTest` | 1 | US-11, US-13 | White-box. Cancel and check-in/out buttons per role |
| `ui.RoleAwareUiTest` | 5 | US-10, US-13; T15 | White-box. Staff, register, edit and archive buttons per role; Nurse typing the register route sees "no access"; next of kin read-only for Nurse; HCA cannot open the edit form |
| `ui.PatientDetailViewModelTest` | 4 | US-04, US-10 | White-box. Admin adds a Nurse to the care team; off-team Nurse sees access denied and no data; Clinician removing themselves loses the record at once |
| `ui.StaffFormViewModelTest` | 3 | US-08; SR-02 | White-box. Role required before submit; duplicate username field error; valid form creates the account |
| `ui.SessionAndLoginViewModelTest` | 10 | US-01, US-02, US-07; SR-03, SR-04 | White-box. R1 tests plus "Session timed out" notice shown once |
| `domain.AuthServiceTest` | 17 | US-01, US-02; FR-03, SR-01–SR-03; T01, T13 | White-box (unchanged from R1, regression) |
| `domain.ValidatorsTest` | 16 | US-06; FR-06, SR-09; MUC-04 | White-box (unchanged from R1, regression) |
| `domain.FormValidatorsTest` | 7 | US-03, US-06; FR-06, SR-09; MUC-04 | White-box (unchanged from R1, regression) |
| `domain.PasswordPolicyTest` | 9 | US-01; SR-02 | White-box (unchanged from R1, regression) |
| `security.PasswordHasherTest` | 7 | US-01; SR-01, SR-10 | White-box (unchanged from R1, regression) |
| `ui.PatientFormViewModelTest` | 11 | US-03, US-05, US-06; MUC-04 | White-box (unchanged from R1, regression) |
| `ui.PatientListViewModelTest` | 4 | US-04, US-05 | White-box (unchanged from R1, regression) |
| **Total** | **416** | | |

### Instrumented tests (emulator)

| Test class | Tests | User stories / requirements covered | White-box or black-box |
|---|---|---|---|
| `data.MigrationTest` | 5 | US-04, US-11, US-18; FR-06; T14 (no data loss on upgrade) | White-box. Real SQLite: migrations 1→2, 2→3, 3→4 and full paths 1→3 and 1→4 keep existing rows and add the new tables |
| `data.AppointmentDaoTest` | 5 | US-11, US-12; FR-04, SR-05, SR-08 | White-box. Runs the clash query and the care-team / own scoped list queries on real SQLite, which the JVM fakes cannot prove |
| **Total** | **10** | | |

## Manual black-box tests

Run by hand on the Pixel 8 emulator with synthetic staff (Alex Admin, Nina N (Nurse), Harry H (HCA), Rita R (Receptionist)) and a synthetic patient. Screenshots are in `docs/evidence/R2/`.

| Screenshot | Story / requirement | What it proves |
|---|---|---|
| `01a-migration-test-failed.png` | US-11; FR-06 | Instrumented run failed before the kotlinx-serialization fix (defect 1 below) |
| `01b-migration-test-passed.png` | US-11; FR-06 | Same run passes after the fix |
| `02-book-appointment.png` | US-11; FR-04 | Receptionist can book an appointment with patient, staff, date, time, type and location |
| `02b-appointment-list.png` | US-11 | Appointment list with date and patient filters shows both bookings for the patient |
| `03-clash-shown.png` | US-12; FR-04 | Overlapping booking for the same patient is refused and the clashing appointment is listed. Back-to-back is allowed |
| `04-receptionist-no-care-access.png` | US-10; SR-05; T11, MUC-02 | Receptionist sees demographics, next of kin and care team, but no care-record access |
| `04a-nurse-no-patients-until-assigned.png` | US-04, US-10; SR-05; T11 | Nurse's patient list shows only the patient whose care team she is on |
| `05-staff-management.png` | US-08, US-09; FR-02 | Admin lists staff with role and status, can add staff and disable others but not themself |
| `06-visit-check-in-out.png` | US-13; FR-04 | HCA checks in and out of their own visit; outcome recorded; appointment becomes Completed |
| `06a-hca-own-appointment.png` | US-13; SR-05 (O scope) | HCA sees only their own appointment, not the Nurse's appointment for the same patient |
| `07-receptionist-visit-times-only.png` | US-13; SR-05; RBAC change 6 | Receptionist sees check-in and check-out times; outcome notes hidden ("not shown to your role") |
| `08-instrumented-tests-passed.png` | All R2 data-layer stories | `connectedDebugAndroidTest`: BUILD SUCCESSFUL on Pixel 8 (AVD), Android 14 |
| `09-session-timeout.png` | US-07; SR-04; T02, MUC-05 | After 5 minutes idle the user is returned to Login with "Session timed out. Please log in again." |
| `10-audit-log.png` | US-18; FR-09, SR-18; T06 | Admin audit viewer lists LOGIN, failed LOGIN, LOGOUT, SESSION_TIMEOUT and STAFF_CREATE with time, user and IDs only (no personal or clinical data) |

These meet the release plan's R2 exit criterion of "denied-access test evidence" (04, 04a, 06a, 07).

## Defects found and fixed in R2

| # | Found by | Defect | Fix |
|---|---|---|---|
| 1 | Instrumented `MigrationTest` (evidence `01a` → `01b`) | The Room migration test crashed on the device. `room-testing` reads `schemas/2.json` with kotlinx-serialization-json 1.8.1, but `androidx.savedstate` brought in serialization core 1.7.3, so the versions clashed at runtime. AGP pins the test classpath to the app's versions, so adding the newer version to `androidTestImplementation` alone did not help | `faf2188` (PR #26): kotlinx-serialization BOM 1.8.1 added as `debugImplementation` only, aligning the debug app and its tests. Release builds are unchanged |
| 2 | Code review of `AppointmentRepository` (US-11) | A Receptionist (ALL scope) could book a Nurse or HCA for a patient whose care team they were not on. That staff member then could not open the patient (T scope), so could neither see nor record the visit | `eadc830`: book and reschedule refuse staff not on the care team, with an inline form error. Tests added in `AppointmentRepositoryRbacTest` and `AppointmentFormViewModelTest`. Recorded as RBAC change 10 |

No other `fix:` commits exist in the R2 history (`58429e1..6073bdf`).

## Changes from R0 design

Recorded in full in `docs/R0-requirements-design/04-rbac-matrix.md`, "Changes in R2". The matrix table is still the source of truth; `PolicyCheckMatrixTest` checks the code against it.

| # | Change | Why |
|---|---|---|
| 1 | `PolicyCheck.require` takes the session, not the role | Care-team (T) and own (O) checks need the user's staff ID |
| 2 | New permission `NEXT_OF_KIN_UPDATE` (Receptionist only) | Clinicians and Nurses may update demographics but only read next of kin |
| 3 | New `CARE_TEAM_READ`, `CARE_TEAM_MANAGE` | The care-team row had no permission in the R0 enum |
| 4 | New `APPOINTMENT_READ` | Admin and HCA may read appointments but not book them |
| 5 | `APPOINTMENT_MANAGE` = book and reschedule; new `APPOINTMENT_CANCEL` (Receptionist only) | Cancel is the appointment form of archive; nothing is deleted |
| 6 | New `VISIT_READ` and `VISIT_TIME_READ` | Expresses "R (time only)" for the Receptionist |
| 7 | **Matrix change:** Admin visits R → R (time only) | Outcome notes are clinical; keeps design decision 1 (no clinical access for Admin) |
| 8 | (O) defined as "the user is the appointment's assigned staff member" | Being on the care team is not enough for an HCA |
| 9 | HCA "C" on visits includes check-out | Check-in and check-out are both part of recording one's own visit |
| 10 | **New booking rule:** booked staff must be on the patient's care team | Keeps bookings consistent with need-to-know (defect 2) |

## Known limitations / residual risks

| Limitation | Risk | Planned in |
|---|---|---|
| **Audit log is tamper-evident only inside the app.** The DAO is append-only (SR-18), but the table is plain SQLite and has no hash chain | Someone with the database file (root or lost device) could edit or delete rows unnoticed (T06, MUC-08) | R3: database encryption (US-17, SR-06). Hash chaining or off-device export to be considered in R4 |
| **Action and audit row are not in one transaction.** The repository writes the change, then the audit row | A crash between the two leaves a change with no audit entry (T06) | R3: wrap both in a Room `withTransaction` |
| **Typing on the keyboard does not reset the inactivity timer.** Only touches count as interaction | A user typing a long entry without touching the screen can be logged out after 5 minutes and lose unsaved input. Fails safe (logs out early), so no security risk | R3, alongside biometric re-authentication (US-19) |
| **List queries rely on the DAO for care-team scoping.** Single-record reads go through `PolicyCheck`; list screens use DAO queries that filter by care team or own staff ID | A mistake in a list query would leak patients or appointments outside the user's team (T11). Mitigated by `AppointmentDaoTest.scopedLists` and the repository RBAC tests | Keep covered by instrumented tests; add a check when new list queries are added in R3 |
| **Instrumented test runs wipe app data.** `connectedDebugAndroidTest` reinstalls the debug app on the emulator | Manual test data (staff, patients, audit rows) is lost and must be re-entered after each run. Test-process only; no effect on users | Accepted. Run manual tests after instrumented tests |
| Database still not encrypted | Patient data readable from an extracted database file (T07, MUC-01) | R3: US-17 |
