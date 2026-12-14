# R3 Test Results: Care Records and Advanced Functionality

## Test run

| Item | Value |
|---|---|
| Date | 14 December 2026, 18:57 GMT (unit tests); 14 December 2026, 18:23 GMT (instrumented tests) |
| Commit | `6d8eafbf955884c70a9b8e7424a973e91b15bc01` (`main` after PR #32) |
| Unit test command | `./gradlew :app:testDebugUnitTest --rerun-tasks` |
| Instrumented test command | `./gradlew connectedDebugAndroidTest` (run separately on the same code; evidence `docs/evidence/R3/01b-encryption-tests-passed.png`) |
| Environment | Windows 11, OpenJDK 25.0.4.1, Gradle 9.6.0. Unit tests on the JVM; instrumented tests on a Pixel 8 emulator (AVD), Android 14 |
| Result | **BUILD SUCCESSFUL** for both commands. Since `525a231` a crashed or empty instrumented run fails the build (defect 1), so this result now means the tests really ran |
| Unit test totals | **478 tests: 478 passed, 0 failed, 0 errors, 0 skipped** (36 classes) |
| Instrumented test totals | **20 tests: 20 passed, 0 failed, 0 skipped** (4 classes) |
| **Overall** | **498 tests, all passed** |
| HTML reports | `app/build/reports/tests/testDebugUnitTest/index.html`, `app/build/reports/androidTests/connected/debug/index.html` |

`PolicyCheckMatrixTest` is parameterised: its 2 test methods run as 200 cases, one per role, permission and scope combination. Without it the suite has 278 tests.

All test data is synthetic, as in R1 and R2.

## Traceability

### Unit tests (JVM): new or changed in R3

| Test class | Tests | User stories / requirements covered | White-box or black-box |
|---|---|---|---|
| `data.CareRecordRepositoryRbacTest` | 12 | US-14, US-15, US-16; SR-05; MUC-02 | White-box. Repository called directly (UI bypassed): Receptionist and Admin cannot read or write any care record; HCA adds observations only and cannot amend notes or edit the plan; Nurse adds all three types and amends notes but only reads the plan; Clinician edits the plan; off-team or removed-from-team staff denied; unknown record ID denied like a forbidden one; every denial audited |
| `data.CareRecordVersioningTest` | 7 | US-15, US-16; T03; MUC-08 | White-box. An amendment creates version 2 linked to version 1 and leaves version 1 unchanged; history lists every version in order with author and time; timeline shows only the latest version; only the latest version can be amended (history never forks); observations cannot be amended; care plan is versioned and a stale edit is rejected; invalid input writes nothing |
| `data.CareRecordDaoAppendOnlyTest` | 2 | US-15; SR-18; T03; MUC-08 | White-box. Every `CareRecordDao` method is an insert or a read; the source has no `@Update`, `@Delete` or replace, so no code path can change or remove a note |
| `domain.CareRecordRulesTest` | 10 | US-14, US-16; FR-05, SR-09 | White-box. Pain score boundaries; content required and at most 2,000 characters; error messages never echo the content; typed labels cannot spoof another field; line endings normalised; care plan requires goals and round-trips |
| `ui.CareRecordUiTest` | 8 | US-14, US-15, US-16; SR-05; MUC-02 | White-box. Receptionist and Admin never see the care records section and a typed route shows "no access"; HCA can add an observation only; Nurse can add and amend notes but not edit the plan; type filter; add observation then amend note shows both versions; validation error saves nothing; Clinician creates and edits the plan with end-of-life preferences; off-team Nurse typing the route sees "no access" |
| `security.KeyManagerTest` | 14 | US-17; SR-06, SR-07, SR-10; T07; MUC-01 | White-box. First run creates a random 32-byte passphrase and saves only AES-GCM ciphertext; round trip; each install gets a different passphrase and IV; tampered ciphertext, tampered IV, wrong key and truncated file all fail instead of returning a wrong key; Keystore key lost with an encrypted DB fails and keeps the file; passphrase zeroed after use, even when opening throws; `toString` and exception messages never show key material. Uses the platform Keystore and `javax.crypto` directly (SR-07: no `security-crypto` dependency in the build) |
| `data.SqliteHeaderTest` | 3 | US-17; SR-06; T07 | White-box. Detects a plaintext SQLite file by its header, so the app knows when to encrypt an R1/R2 database in place |
| `security.ScreenSecurityTest` | 4 | SR-12; T10 | White-box. Release always blocks capture, even if the override were set; debug blocks by default; only the debug evidence override allows capture; the built config has the override off |
| `audit.AuditActionsTest` | 9 | US-18, US-14, US-15, US-16; FR-09; T03, T06 | White-box. R2 tests plus: care record create, amend and care plan update each write one audit row with the new version's ID; rejected care records write nothing |
| `audit.AuditPrivacyTest` | 1 | US-18; SR-10, SR-18; T09 | White-box. Extended to every care record type, an amendment and two plan versions: no observation, symptom, note or end-of-life text reaches an audit row |
| `data.PatientRepositoryRbacTest` | 13 | US-04, US-10; SR-05; MUC-02 | White-box. Unchanged tests; the comment now points to `CareRecordRepositoryRbacTest` for care record permissions |
| `domain.SessionTimeoutTest` | 8 | US-07; SR-04 | White-box. Updated for the `SessionManager` constructor change in defect 1 |
| `ui.SessionAndLoginViewModelTest` | 10 | US-01, US-02, US-07 | White-box. Updated for the `SessionManager` constructor change in defect 1 |

### Unit tests (JVM): unchanged from R2 (regression)

| Test class | Tests | Covered (see R2 results) | White-box or black-box |
|---|---|---|---|
| `domain.PolicyCheckMatrixTest` | 200 | US-10; FR-03, SR-05; T11, T15; MUC-02. Includes the care record rows of the RBAC matrix | White-box |
| `domain.PolicyCheckTest` | 10 | US-10, US-13; SR-05 | White-box |
| `data.StaffRepositoryTest` | 11 | US-08, US-09; FR-02, SR-02 | White-box |
| `data.AppointmentRepositoryRbacTest` | 18 | US-11, US-12; FR-03, FR-04, SR-05 | White-box |
| `data.VisitRepositoryTest` | 7 | US-13; FR-04, SR-05 | White-box |
| `domain.ConflictCheckerTest` | 15 | US-12; FR-04 | White-box |
| `domain.AppointmentRulesTest` | 6 | US-11, US-12; FR-04, FR-06, SR-09 | White-box |
| `audit.AuditDenialTest` | 6 | US-18, US-10; FR-09, SR-05; T06; MUC-02 | White-box |
| `audit.LoginAuditTest` | 7 | US-18, US-01, US-02; FR-09, SR-03; T01, T06 | White-box |
| `audit.AuditLogDaoAppendOnlyTest` | 2 | US-18; SR-18; MUC-08 | White-box |
| `ui.AuditLogViewerTest` | 7 | US-18; FR-09, SR-05 | White-box |
| `ui.AppointmentFormViewModelTest` | 4 | US-11, US-12; FR-04, FR-06 | White-box |
| `ui.AppointmentDetailViewModelTest` | 1 | US-11, US-13 | White-box |
| `ui.RoleAwareUiTest` | 5 | US-10, US-13; T15 | White-box |
| `ui.PatientDetailViewModelTest` | 4 | US-04, US-10 | White-box |
| `ui.StaffFormViewModelTest` | 3 | US-08; SR-02 | White-box |
| `domain.AuthServiceTest` | 17 | US-01, US-02; FR-03, SR-01–SR-03; T01, T13 | White-box |
| `domain.ValidatorsTest` | 16 | US-06; FR-06, SR-09; MUC-04 | White-box |
| `domain.FormValidatorsTest` | 7 | US-03, US-06; FR-06, SR-09; MUC-04 | White-box |
| `domain.PasswordPolicyTest` | 9 | US-01; SR-02 | White-box |
| `security.PasswordHasherTest` | 7 | US-01; SR-01, SR-10 | White-box |
| `ui.PatientFormViewModelTest` | 11 | US-03, US-05, US-06; MUC-04 | White-box |
| `ui.PatientListViewModelTest` | 4 | US-04, US-05 | White-box |
| **Total (both tables)** | **478** | | |

### Instrumented tests (emulator)

| Test class | Tests | User stories / requirements covered | White-box or black-box |
|---|---|---|---|
| `data.EncryptedDatabaseTest` | 6 | US-17; SR-06, SR-07; T07; MUC-01 | White-box. Real SQLCipher and Android Keystore: the file on disk does not start with the SQLite header; plain SQLite cannot open it; reopening through the app keeps the data; a lost Keystore key fails safely and keeps the file; a plaintext database is encrypted in place with every row kept; a plaintext version 4 database is encrypted and then migrated to version 5 by Room |
| `data.MigrationTest` | 7 | US-15, US-04, US-11, US-18; FR-06; T14 | White-box. R2 tests plus migration 4→5 and the full path 1→5: existing rows kept and the `care_record` table added |
| `AppStartupTest` | 2 | US-17 (defect 1 regression) | White-box. `AppContainer` is built without opening the database; session calls before the database is open do not crash |
| `data.AppointmentDaoTest` | 5 | US-11, US-12; FR-04, SR-05, SR-08 | White-box (unchanged from R2, regression) |
| **Total** | **20** | | |

## Manual black-box tests

Run by hand on the Pixel 8 emulator (Android 14) with synthetic staff (Alex Admin, Colin Clinician, Nina Nurse, Harry Helper (HCA), Rita Reception) and a synthetic patient. Screenshots are in `docs/evidence/R3/`. App screenshots 03 to 09 were taken with the debug-only capture override (`-Phospicecare.allowScreenCapture=true`); 02 was taken without it.

| Screenshot | Story / requirement | What it proves |
|---|---|---|
| `01a-instrumented-run-crashed.png` | US-17 | `connectedDebugAndroidTest` printed BUILD SUCCESSFUL although the app process had crashed and no test ran (defect 1 below) |
| `01b-encryption-tests-passed.png` | US-17; SR-06; T07, MUC-01 | After the fixes: 20 tests, 0 failures, 0 skipped, 100% successful, including the 6 encryption tests |
| `02-screenshot-blocked-device.png` | SR-12; T10 | `adb shell screencap` of the home screen gives a 1,376,200-byte image; the same command with HospiceCare in front gives a 0-byte file. `FLAG_SECURE` blocks on-device capture (see "Screen capture evidence") |
| `03-hca-observation.png` | US-14; FR-05 | HCA records an observation (pain score, breathing, nutrition, other notes); it appears on the timeline with author, role and time |
| `04-hca-no-notes.png` | US-14; SR-05; RBAC decision 3 | HCA's care records screen offers only "Add observation": no button to add a symptom or care note |
| `05-note-version-history.png` | US-15; T03, MUC-08 | Nurse amends a care note: version 2 (current) is shown above version 1 (earlier), both with author and time; the original text is kept |
| `06-nurse-care-plan-read-only.png` | US-16; SR-05 | Nurse opens the care plan read-only: no create or edit button |
| `07-clinician-care-plan.png` | US-16; FR-05, ER-01 | Clinician saves the care plan (goals of care, preferred place of care, end-of-life wishes) as version 1 with author and time, and can edit it |
| `08-receptionist-no-care-records.png` | US-10; SR-05; MUC-02 | Receptionist sees demographics, next of kin and care team, but there is no care records entry on the patient screen |
| `09-audit-care-records.png` | US-18; FR-09, SR-18; T03, T06 | Admin audit viewer lists CARE_RECORD_CREATE, CARE_RECORD_AMEND and CARE_PLAN_UPDATE with time, user and record IDs only (no clinical text) |

Release plan R3 exit criteria: "Extracted DB unreadable" is shown by `EncryptedDatabaseTest` (the file has no SQLite header and plain SQLite cannot open it; evidence 01b); "versioning test passes" by `CareRecordVersioningTest` and screenshot 05. A manual `adb pull` of the database on a rooted emulator (MUC-01) is left to the R4 dynamic testing.

## Screen capture evidence

| Capture | Result |
|---|---|
| `adb shell screencap -p` with the home screen in front | `/sdcard/home.png`: **1,376,200 bytes** (a normal image) |
| `adb shell screencap -p` with HospiceCare in front | `/sdcard/app.png`: **0 bytes** (nothing captured) |

This shows `FLAG_SECURE` (SR-12) blocks on-device capture through the system's own screenshot path, which is what screenshots, screen recording and the recent-apps thumbnail use.

Capture from the host side of the emulator (the emulator window's own screenshot tool or a screen recorder on the PC) is **not** blocked. That copies the emulator's display from outside Android, so it is outside the app's control, as is a camera pointed at a real phone. On a real device the equivalent is photographing the screen (see residual risks).

## Defects found and fixed in R3

| # | Found by | Defect | Fix |
|---|---|---|---|
| 1 | Instrumented run (evidence `01a` → `01b`) | **The instrumented run crashed, but Gradle reported BUILD SUCCESSFUL and no tests had run.** Root cause: `AppContainer` built `SessionManager` in `Application.onCreate` and passed it `auditLogger`, which reads `database`. Since US-17 the database is only opened after the Keystore passphrase is unwrapped, so reading it that early threw "Database not open" and killed the app process before any test started. AGP wrote a single `testRunFailed` entry to the JUnit XML but still treated the task as passed | `79b9ec4`: `SessionManager` takes a function that returns the logger, called only when a LOGOUT or SESSION_TIMEOUT row is written (which needs a login, so the database is open by then). `c3a5672`: `AppStartupTest` checks the container is built and session calls work before the database is open. `525a231`: new `verifyConnectedDebugAndroidTest` task, run after every `connectedDebugAndroidTest`, reads the JUnit XML and **fails the build** if the run crashed (`testRunFailed`), any test failed, or no tests ran |
| 2 | Instrumented `EncryptedDatabaseTest` (plaintext upgrade tests) | **The plaintext-to-encrypted upgrade could not create the encrypted copy.** The R1/R2 plaintext database was opened `OPEN_READWRITE` only; SQLCipher's `ATTACH` uses the main connection's flags, so it could not create the new encrypted file (`SQLITE_CANTOPEN`). Existing installs would have stayed unopened instead of being encrypted | `390d930`: open the plaintext file with `OPEN_READWRITE \| CREATE_IF_NECESSARY`. This cannot create the plaintext file itself, because the upgrade only runs when that file exists. Covered by `plaintextDatabase_isEncryptedInPlaceAndKeepsEveryRow` and `plaintextVersion4_isEncryptedThenRoomMigratesItTo5` |

No other `fix:` commits exist in the R3 history (`4940143..6d8eafb`).

## Descoped

| Story | Decision | Why |
|---|---|---|
| US-19 Biometric unlock (FR-10, Should) | Closed as not planned | Optional in the assessment brief. The time was prioritised for security testing of the Must stories (encryption, care record RBAC and versioning). Password login, lockout and the 5-minute timeout (US-01, US-02, US-07) remain the only way in |

## Known limitations / residual risks

| Limitation | Risk | Planned in |
|---|---|---|
| **Care record reads are not audited.** Create, amend, plan updates and every denial are audited; successful reads are not | A team member browsing records they do not need (within their care team) leaves no trace (T06, MUC-02 by an authorised insider) | R4: consider a CARE_RECORD_READ audit action |
| **A Nurse can amend another clinician's note.** The RBAC matrix gives Nurse and Clinician "U\*" on symptoms and care notes within the care team, with no author check | A note's meaning can be changed by someone other than its author. Mitigated: the amendment is a new version with its own author and time, the original is kept, and the amend is audited (T03, MUC-08) | Accepted for R3 (matches the matrix). R4: consider author-only amendment |
| **The old plaintext file is replaced, not securely erased.** The upgrade writes an encrypted copy and atomically renames it over the plaintext file | The plaintext pages may remain in free flash blocks until overwritten; recovering them needs physical or root access to the storage (T07) | Accepted. Flash wear levelling makes secure erase unreliable from an app; only R1/R2 test installs held plaintext, with synthetic data |
| **TRUNCATE journal mode instead of WAL.** SQLCipher keys every new connection with the same passphrase array; WAL opens extra reader connections later, which would find the array already wiped | Trade-off: TRUNCATE uses one connection, so the passphrase can be wiped from memory straight after opening, at the cost of no concurrent reads during a write. No security risk; small performance cost at this data size | Accepted |
| **`FLAG_SECURE` cannot stop photographing the screen** (or host-side emulator capture) | Patient data on screen can be photographed by a person standing nearby (T10) | Accepted. Outside the app's control; mitigated by the 5-minute session timeout |
| **A rooted device during an unlocked session can read memory.** Once the database is open, decrypted pages and records are in the app's memory | An attacker with root on an unlocked, logged-in device could dump the process memory and read patient data, despite encryption at rest (T07, MUC-01) | R4: root and debugger detection, then test with Frida on a rooted emulator |
