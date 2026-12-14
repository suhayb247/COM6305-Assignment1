# R0.1 Requirements Analysis: HospiceCare

**Project:** Secure Hospice Management Application (COM6305 Assessment 1)
**Client (scenario):** A hospice in Leeds; developed by East-West Software Development Company
**Release:** R0: Requirements and Secure Design
**Data policy:** Only synthetic data is used throughout development and testing. No real patient, staff or NHS data.

---

## 1. Scope and context

HospiceCare is an Android app (Kotlin, Jetpack Compose, Room) that lets authorised hospice staff manage patients, staff accounts, appointments, visits and electronic care records. The app is **offline-first**: hospice community teams visit patients at home, where connectivity is unreliable, so the primary data store is an encrypted on-device Room database. Cloud integration is investigated as a design option, not relied on for core operation (see §6).

**In scope:** single-device, multi-user app (shared ward or team device), five staff roles, local encrypted persistence, audit logging, CI build and signing.
**Out of scope:** integration with NHS Spine/PDS, e-prescribing, real NHS numbers, multi-device sync (documented as future work).

### Assumptions
| ID | Assumption | Impact if wrong |
|---|---|---|
| A1 | Devices are hospice-owned and enrolled in MDM with a device screen lock | Device-level protections weaker; app-level lock becomes the only barrier |
| A2 | One device may be shared by several staff on a shift | Requires per-user login, short inactivity timeout and no "remember me" |
| A3 | Devices run Android 10 (API 29) or later | Older devices lack required Keystore features and no longer receive security patches. *Changed in R4 from Android 8.0 (API 26) after the MobSF scan flagged minSdk 26 (see `docs/testing/R4-mobsf-triage.md`).* |
| A4 | The hospice holds a published DSPT assessment and has a Caldicott Guardian | App must support, not replace, organisational IG |

## 2. Stakeholders

| Stakeholder | Interest |
|---|---|
| Patients and families | Confidentiality, dignity, accurate care; next of kin details correct |
| Palliative Care Doctor / Clinician | Full clinical record, care plan authority |
| Nurse | Observations, symptoms, care notes, visit scheduling |
| Healthcare Assistant (HCA) | Basic observations for assigned patients only |
| Receptionist / Admin Staff | Registration and scheduling; **no** clinical access |
| Administrator (IT/System) | Staff accounts, roles, audit review; **no** clinical access |
| Caldicott Guardian / DPO | Lawful, minimal, auditable use of data |
| Regulators (ICO, CQC) | UK GDPR compliance, safe care |

## 3. Functional requirements

These map one-to-one to the eight minimum functional requirements in the brief.

| ID | Requirement | Priority (MoSCoW) | Release | User stories |
|---|---|---|---|---|
| FR-01 | Register, view, update and archive patient profiles: identifier, contact details, next of kin, referral and admission dates, assigned care team | Must | R1 | US-03, US-04, US-05 |
| FR-02 | Create and manage staff accounts: unique ID, work username/email, role, account status (active/disabled/locked), audit timestamps | Must | R2 | US-08, US-09 |
| FR-03 | Authenticate securely and enforce RBAC, least privilege and need-to-know | Must | R1 (auth), R2 (RBAC) | US-01, US-02, US-10 |
| FR-04 | Schedule and manage appointments and visits with conflict detection (staff and patient double-booking) | Must | R2 | US-11, US-12, US-13 |
| FR-05 | Create, view and update electronic care records (symptoms, observations, care notes, care plan), subject to authorisation | Must | R3 | US-14, US-15, US-16 |
| FR-06 | Validate all inputs and persist data in Room | Must | R1 onwards | US-06 |
| FR-07 | Encrypt sensitive records with Keystore-protected keys; handle credentials and tokens safely | Must | R3 | US-17 |
| FR-08 | Integrate with or investigate a cloud service (hosted auth, database or API) | Should | R4 (investigation) | US-20 |
| FR-09 | Record a tamper-evident audit trail of security-relevant and clinical actions | Must | R2–R3 | US-18 |
| FR-10 | Biometric re-authentication after inactivity lock | Should | R3 | US-19 |

## 4. Security requirements (mapped to OWASP MASVS v2.1 and Mobile Top 10 2024)

| ID | Requirement | MASVS control | Mobile Top 10 2024 | Release |
|---|---|---|---|---|
| SR-01 | Passwords stored only as salted PBKDF2-HMAC-SHA256 hashes; never stored or logged in plaintext | AUTH-2, CRYPTO-1 | M1, M10 | R1 |
| SR-02 | Password policy: minimum 15 characters, no composition rules, check against a blocklist of common passwords (NIST SP 800-63B-4) | AUTH-2 | M3 | R1 |
| SR-03 | Lock account for 15 min after 5 consecutive failed logins; generic error message (no username enumeration) | AUTH-2 | M3 | R1 |
| SR-04 | Session locks after 5 minutes of inactivity; full logout on app close; no "remember me" | AUTH-2 | M3 | R2 |
| SR-05 | Authorisation enforced in the domain/repository layer, not only in the UI | AUTH-1 | M3 | R2 |
| SR-06 | Room database encrypted at rest with SQLCipher (AES-256); passphrase randomly generated and wrapped with an AES-GCM key held in Android Keystore (StrongBox where available) | STORAGE-1, CRYPTO-2 | M9, M10 | R3 |
| SR-07 | No deprecated `androidx.security:security-crypto` APIs; use the platform Keystore directly | CRYPTO-1, CODE-3 | M2 | R3 |
| SR-08 | All Room queries parameterised (DAO annotations); no raw string-concatenated SQL | CODE-4 | M4 | R1 |
| SR-09 | Input validation on every form (type, length, format, range), server-side equivalent in the domain layer | CODE-4 | M4 | R1 |
| SR-10 | No patient data, passwords, keys or tokens in Logcat; logging disabled in release builds | STORAGE-2, PRIVACY-1 | M6 | R1 |
| SR-11 | `android:allowBackup="false"`, data-extraction rules exclude all app data | STORAGE-2 | M9 | R1 |
| SR-12 | `FLAG_SECURE` on screens showing patient data (blocks screenshots and recent-apps thumbnails) | PLATFORM-3 | M6 | R3 |
| SR-13 | Only the launcher activity exported; no exported content providers or services | PLATFORM-1 | M8 | R1 |
| SR-14 | Cleartext traffic disabled via Network Security Config; TLS only for any cloud calls | NETWORK-1 | M5 | R4 |
| SR-15 | Release builds signed with a keystore held only in GitHub Secrets; R8 shrinking and obfuscation enabled | RESILIENCE-2, RESILIENCE-3 | M7 | R4 |
| SR-16 | Root and debugger detection with warning, plus Play Integrity investigation | RESILIENCE-1, RESILIENCE-4 | M7, M8 | R4 |
| SR-17 | Dependencies scanned for known vulnerabilities in CI | CODE-3 | M2 | R4 |
| SR-18 | Audit log entries contain no clinical content; append-only (no update or delete DAO methods) | STORAGE-2, PRIVACY-1 | M6 | R2 |

## 5. Non-security non-functional requirements

| ID | Category | Requirement |
|---|---|---|
| NFR-01 | Usability / accessibility | Meets WCAG 2.2 AA principles: 48dp touch targets, content descriptions, supports system font scaling and TalkBack, contrast ≥ 4.5:1 |
| NFR-02 | Performance | Login (including key derivation) completes in < 2 s on a mid-range device; lists of 500 patients scroll without jank |
| NFR-03 | Availability | Core functions work fully offline |
| NFR-04 | Maintainability | MVVM with repository layer; unit tests for domain rules; lint and detekt clean in CI |
| NFR-05 | Portability | minSdk 29 (Android 10), targetSdk current. *Changed in R4 from minSdk 26 after the MobSF finding.* |

## 6. Legal, ethical, professional and operational requirements

### Legal
| ID | Requirement | Source | How the design responds |
|---|---|---|---|
| LR-01 | Health data is **special category data**. Processing needs an Article 6 lawful basis **and** an Article 9 condition | UK GDPR Art. 6, 9; ICO guidance | Hospice relies on Art. 9(2)(h) (health or social care) with DPA 2018 Sch. 1 Part 1. The app records the purpose and does not collect data beyond care needs |
| LR-02 | Data protection by design and default | UK GDPR Art. 25 | Need-to-know RBAC, minimum fields, encryption on by default, no analytics SDKs |
| LR-03 | Appropriate technical security | UK GDPR Art. 32 | SR-01 to SR-18 |
| LR-04 | DPIA required for large-scale special category processing | UK GDPR Art. 35 | DPIA outline produced in R4 evidence |
| LR-05 | UK GDPR and DPA 2018 as amended by the Data (Use and Access) Act 2025 (data protection provisions now in force) | DUAA 2025; ICO | Requirements checked against amended regime; no automated decision-making used |
| LR-06 | Subject access: data must be retrievable per patient | UK GDPR Art. 15 | Per-patient record view; export marked as future work |
| LR-07 | Common law duty of confidentiality continues after death, which is directly relevant to a hospice | Caldicott Principles; NHS confidentiality guidance | Deceased patients are **archived, not deleted**; access rules unchanged after death |

### Ethical
| ID | Requirement |
|---|---|
| ER-01 | Dignity in end-of-life care: sensitive notes (for example, preferred place of death, DNACPR status) visible only to clinical roles |
| ER-02 | Only synthetic data in development, testing, screenshots and video |
| ER-03 | Families' (next of kin) data minimised to name, relationship and contact details |
| ER-04 | Transparency: users see why access is denied, without revealing the data |

### Professional
| ID | Requirement |
|---|---|
| PR-01 | Follow the BCS Code of Conduct: public interest, competence, duty to relevant authority |
| PR-02 | Align with the eight Caldicott Principles: justify purpose, use only when necessary, minimum necessary, need-to-know, everyone understands responsibilities, comply with law, duty to share can be as important as duty to protect, inform patients |
| PR-03 | Support the hospice's DSPT assertions (access control, audit, staff responsibilities) |
| PR-04 | Traceable development: every change linked to a GitHub issue and release |

### Operational
| ID | Requirement |
|---|---|
| OR-01 | Shared devices: fast user switching, 5-minute inactivity lock (SR-04) |
| OR-02 | Lost or stolen device: data unreadable without the Keystore-bound key; remote wipe via MDM (organisational control) |
| OR-03 | Staff leavers: Admin can disable an account immediately; disabled accounts cannot log in |
| OR-04 | Offline home visits: full functionality without a network |
| OR-05 | Backup and recovery: Android auto-backup disabled for confidentiality. **Residual risk:** device loss means data loss until cloud sync exists. Accepted for prototype, flagged in evaluation |

## 7. Cloud service investigation (FR-08), to be completed in R4

Options to evaluate: Firebase Authentication and Firestore (Google), Azure AD B2C and Azure SQL (Microsoft), or a hospice-hosted API. Criteria: UK/EEA data residency, DSPT/NHS suitability, encryption in transit and at rest, cost, offline sync. **Initial position:** a US-headquartered BaaS holding special category data needs a transfer risk assessment and a DPIA, so local-only is justified for the prototype.

## 8. Traceability

Every FR/SR links to user stories (02-user-stories.md), threats (03-threat-model.md), a release (06-release-plan.md) and, from R1 onwards, to GitHub issues and test cases.
