# R4 MobSF triage

**Scan:** MobSF 4.7.2 static analysis of the signed `v4.0.0-R4-rc2` release APK
(`app-release.apk`, SHA-256 `7a23aebc…e5a1a97b`), 14 Dec 2026.
**Result:** security score 71/100 (low risk): 0 high, 7 warning, 2 info, 3 secure, 0 hotspot.
**Evidence:** `docs/evidence/R4/10-mobsf-report.pdf`, `docs/evidence/R4/10-mobsf-summary.png`.
**Branch with the fixes:** `fix/R4-mobsf-findings`.

## How the obfuscated names were resolved

R8 renames every class into `defpackage/` (see SR-15, `07-apk-obfuscated.png`), so each
file MobSF names had to be mapped back before it could be triaged:

1. Rebuilt the release locally (`./gradlew :app:assembleRelease`) and looked each name up
   in `app/build/outputs/mapping/release/mapping.txt` (the same file CI uploads as an
   artifact).
2. The local build is unsigned, so its `BuildConfig` differs slightly from the CI build,
   and R8 names *can* shift between builds. Every class was therefore also confirmed **by
   content**: `dexdump -d` on the local APK, then the strings and API calls inside each
   class were checked against what MobSF reported. For example, `yc1` contains
   `new java.util.Random`, `dj0` contains the `su` paths, and the four "logging" classes
   call `System.out/err.println`. The content matched MobSF's finding for every class, so
   the mapping is the same one as in the scanned build.

## Findings

| # | MobSF finding (severity) | Where | Real class / library | Verdict | Justification | MASVS / CWE |
|---|---|---|---|---|---|---|
| 1 | App can be installed on a vulnerable Android version, minSdk=26 (warning) | Manifest | Our `build.gradle.kts` (`minSdk = 26`) | **Fixed** | `minSdk` raised to **29** (Android 10): Android 8/9 get no security patches, and 10+ always has `GET_SIGNING_CERTIFICATES` and the StrongBox Keystore API. The pre-Android 10 code paths (deprecated `GET_SIGNATURES` fallback, `SDK_INT >= P` checks) were removed. Requirements A3 and NFR-05 updated. | MASVS-CODE-1 / no CWE given by MobSF |
| 2 | Base config is configured to trust system certificates (warning) | `res/xml/network_security_config.xml` | Our network security config | **Accepted risk** | System CAs only is the strictest setting short of pinning: user-installed CAs and debug overrides are *not* trusted, and cleartext is disabled (MobSF also lists that as *secure*). The app has no backend and no `INTERNET` permission, so there is nothing to pin yet. Certificate pinning is deferred until a backend exists; the config now says so. | MASVS-NETWORK-1, MASVS-NETWORK-2 / CWE-295 |
| 3 | This App may request root (Super User) privileges (warning) | `defpackage/dj0` | `com.eastwest.hospicecare.security.IntegrityChecker` (our code) | **False positive** | MobSF matches the `"/system/xbin/su"`, `"/sbin/su"` … strings and root-manager package names. `IntegrityChecker` only **checks whether they exist** (root detection, SR-16); it never executes `su` (no `Runtime.exec` / `ProcessBuilder` anywhere in our code). MobSF's own next finding, "may have root detection capabilities" (*secure*), is the same class. | MASVS-RESILIENCE-1 / CWE-250 |
| 4 | Files may contain hardcoded sensitive information (warning) | `defpackage/j52` | `androidx.lifecycle.viewmodel.ViewModelStoreProvider$Entry` (AndroidX) | **False positive** | Generated `toString()` template `"Entry(key="`. "key" is a map key, not a crypto key. | MASVS-CRYPTO-2 (MSTG-STORAGE-14) / CWE-312 |
| | | `defpackage/jw` | `androidx.compose.foundation.text.input.internal.CoreTextFieldSemanticsModifier` (Compose) | **False positive** | `toString()` template `", isPassword="`: a Boolean flag, not a password. | as above |
| | | `defpackage/lt` | `androidx.compose.runtime.tooling.ComposeStackTraceFrame` (Compose) | **False positive** | `toString()` template `"ComposeStackTraceFrame(groupKey="`. | as above |
| | | `defpackage/n21` | `androidx.compose.runtime.OpaqueKey` (Compose) | **False positive** | `toString()` template `"OpaqueKey(key="`. | as above |
| | | `defpackage/o70` | `androidx.lifecycle.FastSafeIterableMap$Entry` (AndroidX) | **False positive** | `toString()` template `"Entry(key="`. | as above |
| | | `defpackage/tr1` | `com.eastwest.hospicecare.data.entity.StaffSummary` (our code) | **False positive** | Kotlin data-class `toString()` template `", username="`. A username is not a secret, and the class holds no password or hash. | as above |
| | | `defpackage/zr0` | `com.eastwest.hospicecare.ui.login.LoginUiState` (our code) | **Fixed (hardening)** | No secret value is stored in the APK; MobSF matched the template `", password="`. But the generated `toString()` *would* print the typed password if the state were ever logged, put in a crash report or dumped by a debugger. `toString()` now prints `password=<redacted>` (or `<empty>`); `LoginUiStateTest` proves it. | MASVS-STORAGE-2 / CWE-532 |
| 5 | This App uses SQL Cipher. Ensure that secrets are not hardcoded (info) | `defpackage/qg1`, `vq1`, `yb` | `androidx.room.RoomDatabase`, `androidx.compose.animation.SplineBasedFloatDecayAnimationSpec`, `androidx.startup.AppInitializer` (libraries) | **False positive** (information) | The SQLCipher passphrase is 32 random bytes from `SecureRandom`, wrapped with an AES-256-GCM key held in the Android Keystore (`KeyManager`, SR-05/06); it is never in the APK. Evidence `05-stolen-db-unreadable.png`. | MASVS-CRYPTO-2 / CWE-798 |
| 6 | The App logs information (info) | `defpackage/da0`, `e4`, `fa0`, `mi1` | `androidx.compose.ui.focus.FocusOwnerImpl`, `androidx.compose.ui.platform.AndroidComposeView`, `androidx.compose.ui.focus.FocusRequester`, `androidx.compose.ui.text.SaversKt$$ExternalSyntheticLambda33` (all Jetpack Compose) | **False positive** (not our code) | These are `System.out/err.println` calls inside Compose (developer warnings about focus and state saving); they print no app data. **None is our code:** the `checkNoLogging` Gradle task fails the build if anything in `src/main` calls `Log.*`, `println`, `print`, `System.out/err` or `printStackTrace` (SR-10). Logcat evidence: `09-logcat-no-patient-data.png`. | MASVS-STORAGE-2 (MSTG-STORAGE-3) / CWE-532 |
| | | `net/zetetic/database/LogcatTarget`, `…/sqlcipher/SQLiteDatabase` | SQLCipher for Android (library) | **Accepted risk** | SQLCipher's own logging of database errors; it never logs the passphrase, and our code passes no patient data in SQL text (Room binds parameters). | as above |
| 7 | App uses SQLite Database and executes raw SQL query (warning) | `net/zetetic/database/DatabaseUtils`, `…/sqlcipher/SQLiteDatabase` | SQLCipher for Android (library) | **False positive** | Library code that implements `rawQuery`/`execSQL` for Room to call. All queries in our code are Room DAOs with bound `:parameters`. The only `execSQL` calls are in `data/Migrations.kt`: fixed DDL string literals (CREATE TABLE/INDEX) with no interpolation or concatenation, so no user input can reach them. | MASVS-CODE-4 / CWE-89 |
| 8 | The App uses an insecure Random Number Generator (warning) | `defpackage/yc1` | `androidx.profileinstaller.ProfileInstallerInitializer$$ExternalSyntheticLambda0` (AndroidX ProfileInstaller) | **False positive** (library, not security-relevant) | `new java.util.Random().nextInt(…)` picks a random *delay* before writing the baseline (performance) profile. That is not a security value. **Our code uses `java.security.SecureRandom` everywhere:** `PatientRepository` (hospice numbers), `PasswordHasher` (salts), `KeyManager` (DB passphrase). `PatientRepository`'s `random.nextInt` also shows up in the dex as `java.util.Random.nextInt`, because `SecureRandom` inherits that method, but the object is created as `new SecureRandom()`. MobSF did not flag it. | MASVS-CRYPTO-1 (MSTG-CRYPTO-6) / CWE-330 |
| 9 | Shared library: FORTIFY not enabled (warning) | `lib/*/libandroidx.graphics.path.so` (4 ABIs) | AndroidX Graphics Path (native part of Compose `androidx.graphics:graphics-path`) | **Accepted risk** | Prebuilt Google library, which we cannot rebuild. It does have NX, PIE, stack canary and full RELRO. FORTIFY (`_FORTIFY_SOURCE`) only adds bounds checks to libc calls; the library handles vector path geometry from our own Compose UI, not input from users or the network. `libsqlcipher.so` is fortified. Kept up to date by Dependabot. | MASVS-CODE-4 / CWE-676 |
| 10 | Hardcoded secrets: "possible secrets" list (no severity) | Strings | See right | **False positive** | `47fd76cd…1ff7` = SHA-256 of the **release certificate** (`BuildConfig.EXPECTED_CERT_SHA256`, SR-16), public by design and matching apksigner output (`04b-signed-release-verified.png`). `03becceeaa76…` = the Room schema identity hash (same value in `app/schemas/`), and `1d839baa…` = Room's legacy schema hash; both are in `AppDatabase_Impl` and `androidx.room.RoomOpenDelegate`. `555e07ef…`, `0123456789ABCDEF…`, `00112233…`, `000102…99` = constants and test vectors inside `libsqlcipher.so` (SQLite/OpenSSL hex tables). None is a key, password or token. | MASVS-CRYPTO-2 / CWE-798 |

Findings MobSF marked *secure*: cleartext traffic disabled for all domains; root
detection present (`IntegrityChecker`); app signed (v2 scheme, RSA 4096).

## Summary

| Verdict | Count | Findings |
|---|---|---|
| Fixed | 2 | #1 minSdk 26 → 29; #4 `LoginUiState.toString()` redacts the password |
| Accepted risk | 3 | #2 system trust anchors (pinning deferred), #6 SQLCipher logging, #9 FORTIFY in a Google native library |
| False positive | 8 | #3 root strings, #4 (other six classes), #5, #6 (Compose), #7, #8, #10 |

No finding is a real secret in the APK, and the only flagged code of ours that needed a
change is `LoginUiState`. All logging and insecure-random hits are in libraries.

**Observation (not flagged by MobSF):** `data.entity.Staff` is also a data class, so a
generated `toString()` would include `passwordHash` and the salt. On checking, `Staff`
already overrides `toString()` to print only `id`, `role` and `status` (since R1,
`751846d`), and `AuthServiceTest` asserts that the stored account's `toString()` does not
contain the hash. No change was needed. (An earlier version of this note said the hash was
printed; that was wrong.)

## Re-scan

After this branch is merged, the next tagged release candidate is re-scanned with MobSF.
Expected change: the minSdk manifest warning disappears, and `zr0`/`LoginUiState` drops
out of finding #4. The library findings (#4-#9) stay, with the verdicts above.

## Verification on this branch

`./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease`: see the
results in the PR description.
