# R4: Release signing (SR-15)

The release APK is signed **only in GitHub Actions**, with a keystore that exists in two places:
your own computer (outside the repository) and GitHub Secrets. Nothing about the key is in git.

## How it works

`app/build.gradle.kts` reads four environment variables:

| Variable | What it is | Where it comes from in CI |
|---|---|---|
| `HOSPICECARE_KEYSTORE_PATH` | Path to the `.jks` file | Set by the workflow: the secret below is decoded to `$RUNNER_TEMP/hospicecare-release.jks` |
| `HOSPICECARE_KEYSTORE_PASSWORD` | Keystore password | Secret `HOSPICECARE_KEYSTORE_PASSWORD` |
| `HOSPICECARE_KEY_ALIAS` | Name of the key inside the keystore | Secret `HOSPICECARE_KEY_ALIAS` |
| `HOSPICECARE_KEY_PASSWORD` | Key password | Secret `HOSPICECARE_KEY_PASSWORD` |
| (file contents) | The keystore, base64-encoded | Secret `HOSPICECARE_KEYSTORE_BASE64` |

- If any of the four variables is missing (for example on your laptop, or in a pull request),
  the release build is left **unsigned** (`app-release-unsigned.apk`). Nothing is hard-coded.
- When a tag `v*` is pushed, the `release` job decodes the keystore into a temp file, builds,
  checks the signature with `apksigner`, uploads the APK and deletes the temp keystore.
- The build also reads the certificate's SHA-256 digest from the keystore into
  `BuildConfig.EXPECTED_CERT_SHA256`; `IntegrityChecker` compares the installed app against it (SR-16).

## One-off setup (Windows, PowerShell)

### 1. Create the keystore (outside the repository)

`keytool` comes with the JDK. If `keytool` is not on your PATH, use the one bundled with Android Studio:
`& "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"` in place of `keytool` below.

```powershell
New-Item -ItemType Directory -Force "$env:USERPROFILE\hospicecare-keys" | Out-Null

keytool -genkeypair -v `
  -keystore "$env:USERPROFILE\hospicecare-keys\hospicecare-release.jks" `
  -storetype PKCS12 `
  -alias hospicecare-release `
  -keyalg RSA -keysize 4096 `
  -validity 10000 `
  -dname "CN=HospiceCare Release, O=East-West Software Development, C=GB"
```

- keytool asks for a **keystore password**: use a long random one (20+ characters) from a password manager.
- PKCS12 keystores have a single password: the **key password is the same** as the keystore password.
  (If keytool asks for a key password, press Enter to reuse it.)
- Store the password in your password manager and keep a backup copy of the `.jks` file
  somewhere safe (not in the repo, not in OneDrive inside the project folder). If the
  key is lost, no update to the app can ever be signed with the same identity again.
- The keystore stays out of git: `.gitignore` already ignores `*.jks`, `*.keystore`, `*.p12`
  and `keystore.properties`. Check with `git status` that it never appears.

Optional, to see the certificate fingerprint (compare it with the CI output later):

```powershell
keytool -list -v -keystore "$env:USERPROFILE\hospicecare-keys\hospicecare-release.jks" -alias hospicecare-release
```

### 2. Base64-encode it (to the clipboard, not to a file)

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\hospicecare-keys\hospicecare-release.jks")) | Set-Clipboard
```

The base64 text is now on the clipboard, ready to paste in step 3. It is not written to
disk, so it cannot end up in the repository by accident.

### 3. Add the four GitHub Secrets

On GitHub: repository → **Settings** → **Secrets and variables** → **Actions** →
**New repository secret**. Add each of these (name exactly as written):

| Name | Value |
|---|---|
| `HOSPICECARE_KEYSTORE_BASE64` | Paste the clipboard from step 2 (Ctrl+V) |
| `HOSPICECARE_KEYSTORE_PASSWORD` | The keystore password |
| `HOSPICECARE_KEY_ALIAS` | `hospicecare-release` |
| `HOSPICECARE_KEY_PASSWORD` | The same password as `HOSPICECARE_KEYSTORE_PASSWORD` |

`HOSPICECARE_KEYSTORE_PATH` is **not** a secret: the workflow sets it.

Afterwards, clear the clipboard:

```powershell
Set-Clipboard -Value " "
```

### 4. Build a signed release

After the branch is merged into `main`:

```powershell
git checkout main
git pull
git tag v4.0.0-R4
git push origin v4.0.0-R4
```

On GitHub → **Actions**, open the run for the tag. The `Signed release APK` job must be green.
Its "Verify APK signature" step prints the signer and the certificate SHA-256 digest; it
fails if the APK is unsigned, the certificate differs from `BuildConfig.EXPECTED_CERT_SHA256`,
or the APK is debuggable. Download the artifact `hospicecare-v4.0.0-R4` (APK + `mapping.txt`)
from the run's summary page.

### 5. (Optional) Verify the downloaded APK yourself

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs app-release.apk
```

The `Signer #1 certificate SHA-256 digest` must equal the `SHA256:` fingerprint from step 1
(keytool shows it in upper case with colons).

### 6. Turn on GitHub's dependency scanning (SR-17)

Repository → **Settings** → **Advanced Security** (called **Code security** on some accounts) → enable
**Dependency graph**, **Dependabot alerts** and **Dependabot security updates**.
The `Submit dependency graph` job (pushes to `main`) then feeds the app's libraries to
GitHub, and vulnerable versions appear under the **Security** tab.

## Building a signed release locally (optional)

Not needed for the assignment (CI does it). If you want to, set the variables for this
PowerShell window only; the password is typed in hidden and is not saved in the history:

```powershell
$env:HOSPICECARE_KEYSTORE_PATH = "$env:USERPROFILE\hospicecare-keys\hospicecare-release.jks"
$env:HOSPICECARE_KEY_ALIAS = "hospicecare-release"
$secure = Read-Host "Keystore password" -AsSecureString
$plain = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
$env:HOSPICECARE_KEYSTORE_PASSWORD = $plain
$env:HOSPICECARE_KEY_PASSWORD = $plain

.\gradlew :app:assembleRelease --no-configuration-cache

Remove-Item Env:HOSPICECARE_*
Remove-Variable secure, plain
```

`--no-configuration-cache` stops Gradle saving the passwords in its configuration cache on disk.

## Demonstrating the repackaging check (SR-16)

With the variables above still set, run `.\gradlew :app:installReleaseSmoke --no-configuration-cache`.
The `releaseSmoke` build is the release code signed with the **debug** key but expecting the
**release** certificate, exactly like an attacker's re-signed copy, so its login screen shows
the "app signature does not match" warning and an `INTEGRITY_WARNING` audit row is written.
It installs as a separate app (`com.eastwest.hospicecare.smoke`) and does not touch the
normal app's data.

## Rotating or revoking the key

If the keystore or its password may have leaked: create a new keystore (step 1), replace
the four secrets (step 3), and tag a new release. Installed copies signed with the old key
will show the signature warning until they are reinstalled from the new APK.
