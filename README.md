# HospiceCare: Secure Hospice Management Application

COM6305 Secure Development and Deployment, Assessment 1 (Leeds Trinity University).

An offline-first Android app (Kotlin, Jetpack Compose, Room + SQLCipher) for authorised hospice staff to manage patients, staff, appointments, visits and electronic care records, with role-based access control, encryption at rest and audit logging.

> **Synthetic data only.** No real patient, staff or NHS data is used anywhere in this repository.

## Releases
| Release | Focus | Status |
|---|---|---|
| R0 | Requirements and secure design | In progress |
| R1 | Patient registration and basic security | Planned |
| R2 | Appointments and core security | Planned |
| R3 | Care records and advanced functionality | Planned |
| R4 | Advanced security and assurance | Planned |

## Documentation
- [Requirements](docs/R0-requirements-design/01-requirements.md)
- [User stories and misuse cases](docs/R0-requirements-design/02-user-stories-misuse-cases.md)
- [Threat model (STRIDE)](docs/R0-requirements-design/03-threat-model.md)
- [RBAC matrix](docs/R0-requirements-design/04-rbac-matrix.md)
- [Architecture and data model](docs/R0-requirements-design/05-architecture-data-model.md)
- [Release plan](docs/R0-requirements-design/06-release-plan.md)
- [References](docs/R0-requirements-design/references.md)

## Build
Android Studio (latest stable), minSdk 26. Open the project and run the `app` configuration. Release signing keys are never committed; CI signs using GitHub Secrets.
