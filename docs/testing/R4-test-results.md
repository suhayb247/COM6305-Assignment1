# R4 Test Results: Advanced Security and Assurance

## Test run

| Item | Value |
|---|---|
| Date | 14 December 2026, 23:20 GMT |
| Commit | `641a008dd27bd13713db1797357c207b51813662` (`main` after PR #37 and the MobSF re-scan). Branch `docs/R4-close` adds documentation only |
| Command | `./gradlew :app:testDebugUnitTest --rerun-tasks :app:lintDebug` |
| Environment | Windows 11, OpenJDK 25.0.4.1, Gradle 9.6.0, unit tests on the JVM |
| Result | **BUILD SUCCESSFUL** |
| Unit test totals | **504 tests: 504 passed, 0 failed, 0 errors, 0 skipped** (39 classes) |
| Lint | **0 errors, 8 warnings** (7 `UnusedResources`, 1 `RedundantLabel`; none security-related). Security checks such as `ExportedService/Receiver/ContentProvider` and `InsecureBaseConfiguration` are promoted to errors (SR-13, SR-14), so any such finding would fail the build |
| Instrumented tests | Not re-run in R4. No R4 change touches the database layer; the R3 result (20/20, evidence `docs/evidence/R3/01b-encryption-tests-passed.png`) still applies |
| HTML reports | `app/build/reports/tests/testDebugUnitTest/index.html`, `app/build/reports/lint-results-debug.html` |

R3 had 478 unit tests in 36 classes. R4 adds 26 tests in 3 new classes (`IntegrityCheckerTest` 19, `IntegrityMonitorTest` 4, `LoginUiStateTest` 3) and extends one existing test (`AuditPrivacyTest`).

All test data is synthetic, as in R1 to R3.

### CI runs (GitHub Actions)

| Workflow / trigger | Jobs | Result |
|---|---|---|
| Android CI on every push and pull request (including `main`) | Unit tests, lint and debug build; `checkNoLogging` gate (runs before every build) | Passing; R4 pull requests are merged into `main` only with a green run (evidence `01-ci-passing.png`, PR #34) |
| Android CI on pushes to `main` | Submit dependency graph (SR-17) | Passing; feeds Dependabot alerts |
| Signed release on tag `v4.0.0-R4-rc1` | Build signed, minified release; verify APK signature | **Failed** at "Verify APK signature": the signing certificate was read as empty (defect 3). Evidence `04a-signature-check-failed.png` |
| Signed release on tag `v4.0.0-R4-rc2` | as above | **Passed** after the fix in PR #36: one signer, certificate SHA-256 `47fd76cd…1ff7` equals `BuildConfig.EXPECTED_CERT_SHA256`, not debuggable. Evidence `04b-signed-release-verified.png`. MobSF first scan |
| Signed release on tag `v4.0.0-R4-rc3` | as above | **Passed** after PR #37 (minSdk 29, `LoginUiState` redaction). MobSF re-scan |
| Dependabot PR #35 (6 Gradle updates) | Android CI | **Failed**, so not merged (see "Dependabot") |

## Traceability: new or changed tests in R4

| Test / check | Tests | Requirements, misuse cases, threats | White-box or black-box |
|---|---|---|---|
| `security.IntegrityCheckerTest` | 19 | US-20 hardening; SR-16; T05; MUC-06 | White-box. Genuine release on a real phone has no issues; any `su` binary, test-keys build, known root-manager app or read-write `/system` means rooted, and the manifest `<queries>` list every root package; normal mounts are not root; an attached debugger is reported in every build; the debuggable flag is tampering in release but normal in debug; Android Studio and other emulators detected, real phones not; release signed by another key, with an extra signer, or with an unreadable signature is a mismatch; keytool and apksigner digest formats compare equal; debug builds and unsigned releases skip the signature check; everything wrong at once reports every issue and **only warns** |
| `security.IntegrityMonitorTest` | 4 | SR-16, SR-18; T05, T06 | White-box. No decision before the checks run; failed checks warn and write exactly one `INTEGRITY_WARNING` audit row holding check codes only; a clean device is trusted and writes nothing; a second call does not check or audit again |
| `audit.AuditPrivacyTest` (extended) | 1 | SR-10, SR-16, SR-18; T09 | White-box. Now includes an app start that fails every integrity check: the `DEVICE` audit row's entity is only a list of integrity codes, never device or patient data |
| `ui.LoginUiStateTest` | 3 | SR-10; T09; MobSF finding #4 | White-box. `toString()` never contains the typed password and shows `password=<redacted>`; an empty password shows `<empty>`; username and busy flag are kept |
| `domain.AuthServiceTest` (unchanged, R1) | 1 of 17 | SR-01, SR-10; T09 | White-box. The stored `Staff` account's `toString()` does not contain the password hash. `Staff` has overridden `toString()` (id, role, status only) since R1 (`751846d`); re-checked in R4 after the MobSF triage |
| `checkNoLogging` Gradle task (build gate, not a JUnit test) | n/a | SR-10; T09 | White-box. Fails every build if `src/main` calls `Log.*`, `println`, `print`, `System.out/err` or `printStackTrace`. Checked by planting a `Log.d`, which failed the build. Runs in CI before every build. Release R8 rules also strip `android.util.Log` (`-assumenosideeffects`) |

The other 35 classes (477 tests, including `AuthServiceTest`) are unchanged from R3 and pass as a regression suite; see `R3-test-results.md` for their traceability.

## Security testing (black-box and white-box)

Evidence is in `docs/evidence/R4/`. Device tests ran on a Pixel 8 emulator (AVD), Android 14 (API 34), with `adb root`, using synthetic staff and patients.

| Evidence | Tool | What was attempted | Result | Verdict |
|---|---|---|---|---|
| `01-ci-passing.png` | GitHub Actions | Run tests, lint and debug build on PR #34 (R4 hardening) | Android CI green (7 min 49 s) | Pass (SR-15, SR-17) |
| `02-github-secrets.png` | GitHub Actions (Secrets) | Keep the release keystore and passwords out of git (SR-15, T12) | Four `HOSPICECARE_*` repository secrets exist; names only shown, values never visible; keystore ignored by `.gitignore` | Pass |
| `03-dependabot-enabled.png` | GitHub (Dependabot) | Turn on dependency graph, Dependabot alerts and security updates (SR-17, T16) | Enabled | Pass |
| `04a-signature-check-failed.png` | GitHub Actions / apksigner | Signed release on tag `v4.0.0-R4-rc1`; CI compares the signer's certificate with the expected one | apksigner 37.0.0 prints `V2 Signer: certificate SHA-256 digest`, the script looked for `Signer #1 …`, read an empty value and **failed the job** | Defect 3 found; the gate failed safe (no APK published) |
| `04b-signed-release-verified.png` | GitHub Actions / apksigner | Same check on `v4.0.0-R4-rc2` after the fix | v2 scheme, 1 signer, RSA 4096, certificate SHA-256 `47fd76cd…1ff7` matches `EXPECTED_CERT_SHA256`; "not debuggable" | Pass (SR-15) |
| `05-stolen-db-unreadable.png` | adb (`root`, `pull`), PowerShell `Format-Hex` | MUC-01: pull `hospicecare.db` from the app's private storage on a rooted emulator and read it | Pulled (151,552 bytes); the first bytes are random, not the `SQLite format 3` header | Pass (SR-06, T07, MUC-01). Closes the R3 exit criterion left to R4 |
| `06-apk-manifest-one-export.png` | Android Studio APK Analyzer | Search the release APK's manifest for `exported="true"` (MUC-07) | 1 match: `MainActivity` (launcher). `ProfileInstallReceiver` no longer present | Pass after defect 2 (SR-13, T15, MUC-07) |
| `07-apk-obfuscated.png` | Android Studio APK Analyzer | MUC-06: browse `classes.dex` of the release APK for readable app classes | App classes renamed to short names (`e4`, `lv1`, `t01`…); no `com.eastwest.hospicecare` package names visible | Pass after defect 1 (SR-15, T05, MUC-06) |
| `08-apk-no-secrets.png` | Android Studio APK Analyzer | MUC-06: look for keys, passwords or URLs in the release APK's string resources | 97 strings, only UI and library text; no secrets | Pass (MUC-06, T12) |
| `09-logcat-no-patient-data.png` | Logcat (Android Studio) | Use the app with a synthetic patient, then filter Logcat for the app's package and the patient's name | "All log entries are hidden by the filter": nothing logged | Pass (SR-10, T09) |
| `10-mobsf-report.pdf`, `10-mobsf-summary.png` | MobSF 4.7.2 (static) | Static scan of the signed `v4.0.0-R4-rc2` APK | 71/100, 0 high, 7 warning, 2 info; every finding triaged | 2 fixed, 3 accepted, 8 false positives (see "MobSF summary") |
| `11-mobsf-report-after.pdf`, `11-mobsf-summary-after.png` | MobSF 4.7.2 (static) | Re-scan of `v4.0.0-R4-rc3` after the fixes | 74/100, 0 high, 6 warning; minSdk warning gone (Min SDK 29) | Pass (retest) |
| `12-frida-bypass-terminal.png` | Frida 17.31.1 | Spawn the app on the rooted emulator with a script that hooks `PolicyCheck.scopeFor` and returns `ALL` for every role and permission | Hook active; every check by `RECEPTIONIST` (`CARE_RECORD_READ`, `CARE_NOTE_WRITE`, `AUDIT_READ`…) forced to `ALL` | **Control bypassed** (see "Frida finding") |
| `12a-frida-rita-sees-care-records.png` | Frida 17.31.1 | Log in as Rita Reception (Receptionist) and open a patient's care records | Care records timeline shown with an HCA observation and a Nurse's care note, plus "Add observation / symptom / note" buttons | **Control bypassed** (SR-05, T11, MUC-02) |
| `12b-frida-receptionist-wrote-note.png` | Frida 17.31.1 | As the Receptionist, add a care note | Note saved: "Rita Reception (Receptionist) … Written by Receptionist via Frida bypass" | **Control bypassed** |
| `12c-audit-detected-bypass.png` | App audit viewer (Admin) | Check whether the bypass is visible afterwards | `CARE_RECORD_CREATE · SUCCESS · Rita Reception` at 23:08:37: the write is recorded. No row shows the reads | Partial detection (FR-09, SR-18, T06) |
| `12d-without-frida-access-denied.png` | Manual (no Frida) | Same Receptionist, same patient, without the hook | Demographics, next of kin and care team only; no care records entry | Pass: the control works when the app is not tampered with |

### MobSF summary

| | First scan (`v4.0.0-R4-rc2`) | Re-scan (`v4.0.0-R4-rc3`) |
|---|---|---|
| Security score | 71/100 | **74/100** |
| High | 0 | 0 |
| Warning | 7 | **6** |
| Fixed between scans | | minSdk 26 → 29 (finding 1); `LoginUiState.toString()` redacts the password (finding 4) |

The remaining findings are library code or accepted risks (system trust anchors with pinning deferred, SQLCipher logging, FORTIFY missing in `androidx.graphics.path`). The full triage, with the R8 name of every flagged class mapped back to its real class, is in [`R4-mobsf-triage.md`](R4-mobsf-triage.md).

### Frida finding (most important result of R4)

**What happened.** On a rooted emulator, a Frida script hooked `PolicyCheck.scopeFor`, the single function every repository asks before reading or writing. Forcing it to return `ALL` let Rita Reception (Receptionist) **read care records** (`12a`) and **write a care note** (`12b`); the terminal shows every permission check being forced (`12-frida-bypass-terminal.png`). This is MUC-02 (curious receptionist) and T05/T11 succeeding for an attacker who controls the device.

**What the defences did.**

- **Root detection (SR-16) warned but did not block**, by design: availability of end-of-life care outweighs a client-side check that root can hide anyway (`docs/R4-deployment/security-controls.md`, SR-16 decision).
- **The audit log caught the write.** `CARE_RECORD_CREATE` by Rita Reception is in the log (`12c`), so an Admin reviewing a Receptionist's activity would see a clinical write that the role should never be able to make (T06).
- **The reads left no trace.** Successful care record reads are not audited (an R3 residual risk), so the confidentiality breach itself is invisible.
- **Without Frida the control works** (`12d`): the same account sees no care records entry, as in R2 and R3.

**Why it worked.** Every control runs in the app's own process. With root, an attacker can change that process, so any client-side check (RBAC, root detection, signature check) can be switched off. Encryption at rest does not help here because the session is unlocked and the database is open.

**Mitigation.** Move the decision off the device: **server-side authorisation** of every request against the RBAC matrix, plus **app attestation** (Play Integrity / Firebase App Check) so the server can refuse rooted or repackaged clients. See `docs/R4-deployment/cloud-evaluation.md` §4, items 1 and 4.

**Decision.** **Risk accepted for the local-only prototype**: there is no server to move the check to (FR-08 investigated, local-only kept). It is recorded in `docs/R0-requirements-design/03-threat-model.md` §3 and in the residual risks below.

## PBKDF2 timing (NFR-02)

NFR-02 requires login, including key derivation, to complete in under 2 s on a mid-range device. Login runs one PBKDF2 derivation (`AuthService.login` → `PasswordHasher.verify`), so the hash time is the dominant cost. This closes the R1 known gap "PBKDF2 iteration count (210,000) not yet timed on a device".

| Item | Value |
|---|---|
| Date | 15 December 2026 |
| Device | Pixel 8 emulator (AVD), Android 14 (API 34), x86_64 image, on a Windows 11 host with an AMD Ryzen 5 3600 |
| Test | Instrumented `security.PasswordHasherTimingTest`: the real production `PasswordHasher` (unchanged), 1 warm-up hash not counted, then 5 timed hashes at each iteration count with `SystemClock.elapsedRealtimeNanos`. Results reported through `Instrumentation.sendStatus` (no Logcat, SR-10). Asserts the 210,000 median is under 2,000 ms |
| Install | `./gradlew :app:installDebug :app:installDebugAndroidTest` (installs over the existing app, so demo data is kept) |
| Command | `adb shell am instrument -w -e class com.eastwest.hospicecare.security.PasswordHasherTimingTest com.eastwest.hospicecare.test/androidx.test.runner.AndroidJUnitRunner` |
| Result | **OK (1 test)** in both runs |

`connectedDebugAndroidTest` was deliberately not used: it reinstalls the app and wipes the manual test data.

| Iterations | Run | Min (ms) | Median (ms) | Max (ms) | Meets NFR-02 (< 2,000 ms median) |
|---|---|---|---|---|---|
| 210,000 (`DEFAULT_ITERATIONS`, in use) | 1 | 1,042.5 | 1,067.0 | 1,700.2 | Yes |
| 210,000 (`DEFAULT_ITERATIONS`, in use) | 2 | 1,640.9 | 1,657.1 | 1,660.0 | Yes |
| 600,000 (OWASP figure for PBKDF2-HMAC-SHA256) | 1 | 2,698.1 | 2,766.8 | 3,225.8 | No |
| 600,000 (OWASP figure for PBKDF2-HMAC-SHA256) | 2 | 2,822.5 | 4,646.6 | 4,678.1 | No |

**Reading the result.** At the current 210,000 iterations every timed hash, in both runs, was under 2 s (worst 1,700 ms), so NFR-02 is met on this device, but with less margin than the design's 0.5–1 s target. At 600,000 iterations no hash was under 2 s, so raising the count to the OWASP figure would break NFR-02 here. `DEFAULT_ITERATIONS` is therefore left at 210,000 (OWASP's figure for PBKDF2-HMAC-SHA512, not SHA-256); the gap to the OWASP SHA-256 figure is a residual risk, offset by the 15-character minimum, the blocklist and lockout (SR-02, SR-03) and by the encrypted database (SR-06), which keeps the hashes unreadable to anyone who copies only the database file (MUC-01, `05-stolen-db-unreadable.png`).

**Limits.** This is an emulator, not a real mid-range phone, so the result is indicative only. The emulator's x86_64 code runs on a desktop CPU, which is usually faster than a mid-range phone CPU, but it also shares that CPU with Windows and Android Studio. The two runs differ by up to about 60% (210,000 median 1,067 vs 1,657 ms), which points to host load rather than the code. A timing on a real mid-range phone is still needed to confirm NFR-02 before production.

## Defects found and fixed in R4

| # | Found by | Defect | Evidence | Fix |
|---|---|---|---|---|
| 1 | Release APK review (`mapping.txt`, APK Analyzer) | **R8 did not obfuscate the app's own code.** The R3 `packageScope` setting limited optimisation to libraries, so app classes such as `PolicyCheck` kept readable names, which helps a reverse engineer (MUC-06, T05) | `07-apk-obfuscated.png` (after) | `494979a`: R8 covers app code (337 app classes renamed in `mapping.txt`), release `isDebuggable = false`; `c179dee`: `releaseSmoke` build type to run the R8 build on the emulator |
| 2 | Merged release manifest review | **`androidx.profileinstaller.ProfileInstallReceiver` was exported** (`exported="true"`, guarded by the `DUMP` permission), merged in from a library, breaking SR-13 "only the launcher activity exported" (MUC-07, T15) | `06-apk-manifest-one-export.png` | `052fcdd`: removed with `tools:node="remove"`; `b7dc386`: silence lint `MissingClass` on the removed receiver. Lint export checks promoted to errors (`ce720b0`) |
| 3 | CI, tag `v4.0.0-R4-rc1` | **CI signature check read an empty certificate digest.** apksigner 37.0.0 prints `V2 Signer: certificate SHA-256 digest`; the script only matched the older `Signer #1 …` format, so `ACTUAL` was empty. The job failed (safe), but no signed release could be produced | `04a-signature-check-failed.png` → `04b-signed-release-verified.png` | `1c87098` (PR #36): pin build-tools 37.0.0, parse every `… certificate SHA-256 digest:` line, require exactly one signer and one 64-hex digest, never compare empty values |
| 4 | Code review of the same CI step while fixing defect 3 | **An apksigner failure was hidden by the pipe.** `apksigner … \| tee apksigner.txt` ran under the default `bash -e` without `pipefail`, so the step took `tee`'s exit code and a failed verification would not stop the job | Workflow diff in `1c87098` | `1c87098`: `shell: bash` (GitHub runs it with `-o pipefail`) |
| 5 | Code review of the same CI step | **The `aapt2` debuggable check could short-circuit.** `aapt2 dump badging \| grep -q` lets `grep` exit at the first match; `aapt2` can then die of SIGPIPE, and under `pipefail` the `if` would read that as "not debuggable" | Workflow diff in `1c87098` | `1c87098`: write `aapt2` output to `badging.txt`, then `grep` the file |
| 6 | MobSF finding 1 (`10-mobsf-summary.png`) | **`minSdk = 26`** allowed install on Android 8/9, which get no security patches | `10-mobsf-summary.png` → `11-mobsf-summary-after.png` | `3b87eb6`: `minSdk` 29; removed the pre-Android 10 code paths (`GET_SIGNATURES` fallback, `SDK_INT >= P` checks); requirements A3 and NFR-05 updated |
| 7 | MobSF finding 4 (`10-mobsf-report.pdf`) | **`LoginUiState.toString()` could print the typed password.** The Kotlin data class's generated `toString()` included `password`, so a log line, crash report or debugger dump would expose it (SR-10, T09) | `LoginUiStateTest` (3 tests) | `cfbd0f9`: `toString()` prints `password=<redacted>` or `<empty>` |

**Checked, no defect: `Staff.toString()`.** The MobSF triage first noted that the `Staff` data class could print the password hash and salt. On checking, `Staff` has overridden `toString()` to print only `id`, `role` and `status` since R1 (`751846d`), and `AuthServiceTest` already asserts the hash is not in it. No fix was needed; the triage note has been corrected.

## Dependabot

Dependabot opened **PR #35** grouping **6 Gradle dependency updates** (minor and patch bumps). Its Android CI run **failed**, so the PR is **not merged**.

This is the intended gate, not a problem to work around. `dependabot.yml` says an update is only merged if tests and lint pass: an update that breaks the build would otherwise reach `main` and the next signed release. Dependency updates matter for security (SR-17, T16), but they are code changes like any other and must pass the same checks. PR #35 stays open until the updates are made compatible (or Dependabot re-groups them), then it is re-run through CI. Security-only alerts would still raise their own PRs through the same gate.

## Known limitations / residual risks

Final list for the report.

| Limitation | Risk | Mitigation / decision |
|---|---|---|
| **Client-side enforcement can be bypassed with root and Frida** | An attacker who controls the device can switch off RBAC, root detection and the signature check (shown in R4: `12`, `12a`, `12b`; T05, T11, MUC-02) | Accepted for the local-only prototype. Production: server-side authorisation and app attestation (`cloud-evaluation.md` §4) |
| **Care record reads are not audited** | A bypass or a curious insider within the care team can read records without trace; in R4 the Frida reads left no audit row (T06) | Accepted for the prototype. Future: a `CARE_RECORD_READ` audit action (and server-side access logs once a backend exists) |
| **Audit log is tamper-evident only in-app** | The DAO is append-only (SR-18), but the log lives in the same database on the same device; with root and the unlocked session an attacker could change or delete rows directly | Accepted. Production: ship audit events to a server or write-once store |
| **Certificate pinning deferred** | No backend, no `INTERNET` permission, so nothing to pin yet; the network config trusts system CAs only and blocks cleartext and user CAs (SR-14, MobSF finding 2) | Add a `<pin-set>` (SPKI hash plus backup) when an API host exists |
| **`FLAG_SECURE` cannot stop host-side capture or photographing the screen** | Patient data on screen can be captured from the emulator host or photographed by someone nearby (T10) | Accepted. Outside the app's control; reduced by the 5-minute session timeout |
| **FORTIFY missing in `androidx.graphics.path`** | Prebuilt Google native library without `_FORTIFY_SOURCE` bounds checks (MobSF finding 9) | Accepted. Has NX, PIE, stack canary and full RELRO; handles only our own UI geometry; kept current by Dependabot |
| **Device loss means data loss** | No backend and backups disabled for confidentiality (SR-11), so a lost or broken device loses its records (T14, OR-05) | Accepted for the prototype. Production: Azure UK South backend with UK-region backups (`cloud-evaluation.md` §5) |
| **Biometric unlock descoped** | US-19 (FR-10, Should) not built; staff must type a 15+ character password after every timeout | Accepted (decided in R3). Password login, lockout and timeout remain the only way in |
