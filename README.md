# HospiceCare: Secure Hospice Management Application

COM6305 Secure Development and Deployment, Assessment 1 (Leeds Trinity University).

An offline-first Android app (Kotlin, Jetpack Compose, Room + SQLCipher) for authorised hospice staff to manage patients, staff, appointments, visits and electronic care records, with role-based access control, encryption at rest and audit logging.

> **Synthetic data only.** No real patient, staff or NHS data is used anywhere in this repository.

## Releases
| Release | Focus | Status |
|---|---|---|
| R0 | Requirements and secure design | Done |
| R1 | Patient registration and basic security | Done |
| R2 | Appointments and core security | Done |
| R3 | Care records and advanced functionality | Done |
| R4 | Advanced security and assurance | In progress |

## Documentation
- [Requirements](docs/R0-requirements-design/01-requirements.md)
- [User stories and misuse cases](docs/R0-requirements-design/02-user-stories-misuse-cases.md)
- [Threat model (STRIDE)](docs/R0-requirements-design/03-threat-model.md)
- [RBAC matrix](docs/R0-requirements-design/04-rbac-matrix.md)
- [Architecture and data model](docs/R0-requirements-design/05-architecture-data-model.md)
- [Release plan](docs/R0-requirements-design/06-release-plan.md)
- [References](docs/R0-requirements-design/references.md)

## Build
Android Studio (latest stable), minSdk 29 (Android 10). Open the project and run the `app` configuration. Release signing keys are never committed; CI signs using GitHub Secrets.

## Security notes for developers

### Encrypted database (US-17)
`hospicecare.db` is encrypted with SQLCipher (AES-256). Its random 32-byte passphrase is wrapped with an AES-256-GCM key in Android Keystore (StrongBox where available) and saved only as ciphertext in `noBackupFilesDir`. An existing plaintext database from R1/R2 is encrypted in place on the first start of this build. If the Keystore key is lost, the app shows an error screen and never opens an unencrypted database. Clearing the app's data deletes the records and the key together, and the app then starts fresh.

### Screenshots and FLAG_SECURE (SR-12)
Every screen sets `FLAG_SECURE`: screenshots, screen recording and the recent-apps thumbnail are blocked, in debug builds too. To take evidence screenshots, install a debug build with the override:

```
./gradlew :app:installDebug -Phospicecare.allowScreenCapture=true
```

Reinstall without the flag (`./gradlew :app:installDebug`) when you have finished. Release builds ignore the flag and always block capture. Run the unit tests without the flag: `ScreenSecurityTest` checks the default is off.
