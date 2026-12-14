# R4: Security controls traceability (SR-01 to SR-18)

Where each security requirement from `docs/R0-requirements-design/01-requirements.md` §4 is
implemented, and how it is verified. Paths are relative to `app/src/` unless stated.
Unit tests run on every push in CI (`.github/workflows/android-ci.yml`); instrumented tests
run on the emulator only (`connectedDebugAndroidTest`, not in CI).

**Status key:** ✅ implemented and verified · ⚠️ implemented, with a manual step or limitation noted

| ID | Requirement (short) | Implemented in | Verified by | Status |
|---|---|---|---|---|
| SR-01 | PBKDF2-HMAC-SHA256, per-user salt, constant-time compare | `main/.../security/PasswordHasher.kt`, `domain/AuthService.kt` | `test/.../security/PasswordHasherTest.kt`, `domain/AuthServiceTest.kt` | ✅ R1 |
| SR-02 | 15+ characters, no composition rules, blocklist | `domain/PasswordPolicy.kt`, `main/resources/common-passwords.txt`, `data/StaffRepository.kt` | `PasswordPolicyTest.kt`, `StaffRepositoryTest.kt` | ✅ R1 |
| SR-03 | Lock 15 min after 5 failures; generic message | `domain/AuthService.kt`, `ui/login/LoginViewModel.kt` | `AuthServiceTest.kt` (`fifthFailure_locksFor15Minutes`, `lockExpiresAfter15Minutes`, …), `LoginAuditTest.kt`, evidence R1 `05-lockout.png` | ✅ R1 |
| SR-04 | 5-min inactivity lock, logout on close, no "remember me" | `domain/SessionManager.kt`, `MainActivity.kt`, `AppContainer.kt` | `SessionTimeoutTest.kt`, `SessionAndLoginViewModelTest.kt`, evidence R2 `09-session-timeout.png` | ✅ R2 |
| SR-05 | RBAC in domain/repository layer | `domain/PolicyCheck.kt`, `domain/Permission.kt`, every `data/*Repository.kt` | `PolicyCheckTest.kt`, `PolicyCheckMatrixTest.kt`, `PatientRepositoryRbacTest.kt`, `AppointmentRepositoryRbacTest.kt`, `CareRecordRepositoryRbacTest.kt`, `AuditDenialTest.kt` | ✅ R2 |
| SR-06 | SQLCipher AES-256; passphrase wrapped by Keystore AES-GCM key | `data/EncryptedDatabaseOpener.kt`, `security/KeyManager.kt`, `security/WrappingKeyProvider.kt`, `security/Passphrase.kt` | `KeyManagerTest.kt`, `SqliteHeaderTest.kt`; instrumented `EncryptedDatabaseTest.kt`; evidence R3 `01b-encryption-tests-passed.png` | ✅ R3 |
| SR-07 | No `androidx.security:security-crypto` | Platform Keystore + `javax.crypto` only (`security/`) | No such dependency in `gradle/libs.versions.toml` or `app/build.gradle.kts`; Dependabot would show it if added | ✅ R3 |
| SR-08 | Parameterised Room DAOs only | `data/dao/*.kt` (`@Query` with bind parameters); `Migrations.kt` uses fixed DDL strings only | Room compiler checks every query at build time; instrumented `AppointmentDaoTest.kt`, `MigrationTest.kt` | ✅ R1 |
| SR-09 | Validation on every form, repeated in the domain layer | `domain/Validators.kt`, `domain/AppointmentRules.kt`, `domain/CareRecordRules.kt`, form ViewModels | `ValidatorsTest.kt`, `FormValidatorsTest.kt`, `AppointmentRulesTest.kt`, `CareRecordRulesTest.kt` | ✅ R1 |
| SR-10 | No sensitive data in Logcat; no logging in release | No `Log`/`println` in app code. **R4:** `checkNoLogging` Gradle task fails every build if one is added; R8 `-assumenosideeffects` strips `android.util.Log` from release (`main/keepRules/rules.keep`) | Build gate (runs in CI before every build; checked by planting a `Log.d`, which failed the build); `PasswordHasherTest.kt` (`toString` hides hash) | ✅ R1, R4 |
| SR-11 | `allowBackup="false"`, extraction rules exclude all | `main/AndroidManifest.xml`, `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`; DB key in `noBackupFilesDir` | Manifest review; MobSF static scan (R4 testing) | ✅ R1 |
| SR-12 | `FLAG_SECURE` on patient screens | `security/ScreenSecurity.kt`, `MainActivity.kt` (forced on in release) | `ScreenSecurityTest.kt`; evidence R3 `02-screenshot-blocked-device.png` | ✅ R3 |
| SR-13 | Only launcher activity exported | `main/AndroidManifest.xml`. **R4:** removed the library-merged `androidx.profileinstaller.ProfileInstallReceiver` (was `exported="true"`) with `tools:node="remove"` | Merged release manifest (below); lint `ExportedService/Receiver/ContentProvider` promoted to errors | ✅ R4 |
| SR-14 | No cleartext traffic; TLS only | **R4:** `res/xml/network_security_config.xml` (`cleartextTrafficPermitted="false"`, system CAs only), referenced from the manifest with `usesCleartextTraffic="false"` | Merged manifest; lint `InsecureBaseConfiguration` is an error. The app holds no `INTERNET` permission, so this is defence in depth for FR-08 | ✅ R4 |
| SR-15 | Release signed with key held only in GitHub Secrets; R8 | **R4:** `app/build.gradle.kts` reads `HOSPICECARE_*` env vars (unsigned if absent); `optimization { enable = true }` now covers the app's own code (R3 `packageScope` had excluded it); `isDebuggable = false`; CI `release` job on tags `v*` | CI "Verify APK signature" step (`apksigner`, certificate equals `EXPECTED_CERT_SHA256`, not debuggable); local check: 337 app classes renamed in `mapping.txt`; `releaseSmoke` R8 build launched on the emulator | ⚠️ Needs keystore + secrets (see `signing.md`) and a `v*` tag |
| SR-16 | Root and debugger detection with warning; Play Integrity investigation | **R4:** `security/IntegrityChecker.kt` (root: su paths, test-keys, rw system, root apps; debugger; emulator; APK certificate vs release), `security/AndroidDeviceSignals.kt`, `security/IntegrityMonitor.kt`, `ui/common/IntegrityWarningBanner.kt`, `AuditAction.INTEGRITY_WARNING` | `IntegrityCheckerTest.kt` (19 tests), `IntegrityMonitorTest.kt`, `AuditPrivacyTest.kt`; on the emulator the `releaseSmoke` build showed EMULATOR + SIGNATURE_MISMATCH and wrote `INTEGRITY_WARNING · FAILED · DEVICE EMULATOR,SIGNATURE_MISMATCH` | ⚠️ Warns only, by design (below) |
| SR-17 | Dependencies scanned for known vulnerabilities in CI | **R4:** `.github/dependabot.yml` (Gradle + Actions, weekly); CI `dependency-submission` job sends the release dependency graph to GitHub on every push to `main` | Dependabot alerts / security PRs in the GitHub Security tab | ⚠️ Enable dependency graph + Dependabot alerts in repo settings (`signing.md` step 6) |
| SR-18 | Audit log: no clinical content, append-only | `data/dao/AuditLogDao.kt` (insert + read only), `audit/AuditLogger.kt` (enum/ID-only parameters), `data/entity/AuditLog.kt` | `AuditLogDaoAppendOnlyTest.kt`, `AuditPrivacyTest.kt` (now including integrity rows), `AuditActionsTest.kt` | ✅ R2 |

## SR-13: exported components in the merged release manifest

From `app/build/intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml` after R4:

| Component | Source | Exported |
|---|---|---|
| `com.eastwest.hospicecare.MainActivity` (launcher) | app | **true** (required for the launcher) |
| `androidx.room.MultiInstanceInvalidationService` | Room | false |
| `androidx.startup.InitializationProvider` | androidx.startup | false |
| ~~`androidx.profileinstaller.ProfileInstallReceiver`~~ | profileinstaller | removed in R4 (was true, guarded by `DUMP`) |

## SR-16: decision and trade-off

**Decision: warn and audit, never block.** A failed check shows a banner on the login screen
that cannot be dismissed and writes one `INTEGRITY_WARNING` audit row per app start (actor
none, entity type `DEVICE`, entity = failed check codes). Staff can still log in.

- **Why not block:** availability of end-of-life care. A clinician on a home visit may need
  the care plan immediately; false positives (custom ROMs, unusual vendor builds) would
  lock them out. Client-side checks can also be bypassed by an attacker with root (Magisk
  DenyList, Frida), so blocking would add little real protection. The controls that hold
  on a compromised device are encryption at rest (SR-06), domain-layer RBAC (SR-05) and
  the audit trail (SR-18).
- **Accepted residual risk:** the app runs on a rooted or tampered device, after warning the user and
  recording it for the administrator. Device compliance is an organisational control
  (MDM, assumption A1).
- **Limits of detection:** Magisk can hide su and rename its app; emulator heuristics can be
  spoofed; the expected certificate digest is inside the APK, so a skilled attacker can
  patch it together with the check. These will be demonstrated in R4 testing (Frida).
- **Play Integrity API (investigated, not built):** Google signs a verdict about the device
  and app (`MEETS_DEVICE_INTEGRITY`, `PLAY_RECOGNIZED`) that a **server** must verify. It is
  much harder to fake than on-device checks, but it needs (1) a backend to verify tokens
  and act on them, (2) distribution through Google Play, and (3) Google Play services on
  the device. HospiceCare is offline-first with no backend (FR-08 investigation), so it
  is recorded as future work for when a hospice-hosted API exists.

## SR-17: choice of dependency scanning

Chosen: **GitHub dependency graph (via `gradle/actions/dependency-submission`) + Dependabot**.

| Option | Why not chosen / chosen |
|---|---|
| Gradle dependency verification (`verification-metadata.xml`) | Checks that downloaded files match recorded checksums (supply-chain integrity), but does **not** look for known vulnerabilities, so it would not meet SR-17. It also needs regenerating for every Dependabot update, and AGP downloads a different `aapt2` per OS, so metadata generated on Windows fails on the Linux CI runner. |
| OWASP Dependency-Check | Scans against the NVD, but first downloads the whole NVD database: impractically slow without an NVD API key (another secret to manage), and several minutes even with one. It also reports many false positives for Android AARs. |
| **Dependency submission + Dependabot (chosen)** | About 1–2 minutes in CI and no new secrets. It resolves the real `releaseRuntimeClasspath`, including transitive libraries, and GitHub checks it against the GitHub Advisory Database. Vulnerabilities appear as Dependabot alerts with automatic fix PRs, and every fix PR must pass the full CI. Free for private repositories. |

Limitation: alerts are shown in the Security tab rather than failing the build. If the
repository is made public (or GitHub Advanced Security is available), adding
`actions/dependency-review-action` to pull requests would make a PR that introduces a
vulnerable dependency fail CI.

## SR-10: why a Gradle task and not lint or detekt

Android Lint has no built-in "no `Log` calls" rule (its log checks only cover tag length and
Timber). A custom lint rule needs a separate module built against `lint-api`, and detekt
adds a Gradle plugin that tends to lag new Kotlin/AGP releases (this project uses Kotlin
2.2 and AGP 9.5). The `checkNoLogging` task in `app/build.gradle.kts` is one regular
expression with no new dependency. It runs before every build (`preBuild`), so lint, tests
and CI all fail if logging is added.
