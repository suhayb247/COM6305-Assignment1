# R1 Test Results: Patient Registration and Basic Security

## Test run

| Item | Value |
|---|---|
| Date | 6 December 2026, 04:09 GMT |
| Commit | `879cbf8d8ef1726a38f70df54766d27a11aa7af9` (`main` after PR #23), with the two template tests removed on branch `chore/R1-close` |
| Command | `./gradlew :app:testDebugUnitTest :app:assembleDebug --rerun` |
| Environment | macOS, OpenJDK 25.0.3, Gradle 9.6.0, JVM unit tests (no emulator) |
| Result | **BUILD SUCCESSFUL**. Debug APK assembled. |
| Totals | **78 tests: 78 passed, 0 failed, 0 errors, 0 skipped** |
| HTML report | `app/build/reports/tests/testDebugUnitTest/index.html` |

All test data is synthetic: NHS-format numbers from the `999` range, which is never issued to patients, and phone numbers from Ofcom's reserved drama ranges.

## Traceability

| Test class | Tests | User stories / requirements covered | White-box or black-box |
|---|---|---|---|
| `domain.ValidatorsTest` | 16 | US-06; FR-06, SR-09; MUC-04 (SQL injection payload rejected) | White-box. Equivalence partitioning and boundary values, e.g. 50/51-character names, check digit 0 and the impossible check digit 10 |
| `domain.FormValidatorsTest` | 7 | US-03, US-06; FR-06, SR-09; MUC-04 | White-box. Boundaries such as a 200/201-character address, 29 Feb in leap and non-leap years, dates before 1900 |
| `security.PasswordHasherTest` | 7 | US-01; SR-01, SR-10 | White-box. Salt uniqueness, 16-byte salt, 256-bit output, password array wiped, `toString` hides the hash |
| `domain.PasswordPolicyTest` | 9 | US-01; SR-02 (NIST SP 800-63B-4) | White-box. Boundaries at 14/15 and 128/129 code points; blocklist matching ignores case |
| `domain.AuthServiceTest` | 17 | US-01, US-02; FR-03, SR-01, SR-02, SR-03; T01, T13 | White-box. Injected clock and fake `StaffDao`: 4 vs 5 failures, lock at 14 vs 15 minutes, counter reset, identical result for unknown user and wrong password |
| `ui.PatientFormViewModelTest` | 11 | US-03, US-05, US-06; FR-01, FR-06, SR-09; MUC-04 | White-box. Each field invalid on its own disables Save; duplicate NHS-format number blocked and nothing written; edit keeps the patient's own number |
| `ui.PatientListViewModelTest` | 4 | US-04 (list and search only), US-05; FR-01, LR-07 | White-box. Archived (discharged or deceased) patients hidden; record kept, no delete |
| `ui.SessionAndLoginViewModelTest` | 7 | US-01, US-02, US-07 (logout part); SR-03 | White-box. Generic login error, lockout message with remaining time, logout clears the session, first-run setup refused once staff exist |
| **Total** | **78** | | |

**Black-box testing:** none in this run. All 78 are JVM unit tests written with knowledge of the code. The release plan's R1 exit criterion also requires a **manual login and registration test**, to be recorded in `docs/evidence/` (see Known gaps). Black-box UI tests (Compose UI Test) and the manual misuse-case tests are planned for R2–R4.

**Checking that the tests can fail:** during development, two rules were switched off on purpose, in a single run, to confirm the tests detect them:
- "Save disabled while a field is invalid"
- the duplicate NHS-format number check in `PatientRepository`

4 of the 11 `PatientFormViewModelTest` tests then failed:
- `saveIsDisabledOnANewEmptyForm`
- `saveIsEnabledOnlyWhenEveryFieldIsValid`
- `anySingleInvalidFieldDisablesSave`
- `duplicateNhsNumber_isBlockedWithAClearMessage`

Both rules were then restored.

## Defects found and fixed during R1

The git history contains no `fix:` commits. Each defect below was found and fixed **before** its code was first committed, so the history only shows the corrected version. They are listed from the development notes for transparency.

| # | Found by | Defect | Fix |
|---|---|---|---|
| 1 | Unit test `ValidatorsTest.phone_rejectsWrongLengthForeignOrLetters` (US-06) | The UK phone rule accepted a mobile number one digit short (`0770090012`), because a single length range was used for both mobiles and landlines | Separate rules: mobile `07` + exactly 9 digits; landline `01`/`02`/`03` + 8 or 9 digits. Test passes |
| 2 | Compiler, first run of `AuthServiceTest` (US-01) | Test code called the `suspend` function `count()` outside a coroutine. This was a defect in the test, not the app | The test checks the fake DAO's row count directly |
| 3 | Code review of `PatientRepository` (US-03) | The hospice number was formatted with the device's language settings, so a phone set to Arabic would produce Arabic-Indic digits in an identifier | Formatted with `Locale.ROOT`, so the digits are always ASCII |

## Known gaps carried to R2

| Gap | Risk until fixed | Planned in |
|---|---|---|
| **No RBAC.** Any logged-in user can view, register, edit and archive every patient. The patient list is not limited to the user's care team. `PatientRepository` has 7 `TODO(R2-PolicyCheck)` markers where the checks will go | Staff can see records they do not need (T11, T15; MUC-02) | R2: US-10, US-04 (SR-05) |
| **No session timeout.** A logged-in session stays open until Logout or the app is closed | The next person on a shared device can see the previous user's patients (T02, MUC-05) | R2: US-07 (SR-04) |
| **No audit log.** Account lockouts, logins and patient changes are not recorded. US-02 requires lockouts to be audited | Misuse cannot be detected or investigated | R2: US-18 |
| **Database not encrypted.** Room uses plain SQLite | Patient data readable from an extracted database file (root access or a lost device) | R3: US-17 (SQLCipher with an Android Keystore key) |
| **Manual black-box test not yet recorded** | R1 exit criterion not yet evidenced | Before tagging `v1.0.0-R1`: record login and registration on a device in `docs/evidence/` |
| PBKDF2 iteration count (210,000) not yet timed on a device | Login may be too slow or too fast against NFR-02 (< 2 s) and the 0.5–1 s target in the design | R2: measure on the test phone and adjust |
