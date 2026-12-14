# R0.3 Threat Model (STRIDE)

**Method:** STRIDE per element of the data flow diagram (Shostack, 2014), with risks rated as Likelihood × Impact on a 1–3 scale (score 1–9). Threats are cross-referenced to the OWASP Mobile Top 10 (2024) and MASVS v2.1. Reviewed at each release.

## 1. Data flow diagram (Level 0)

```mermaid
flowchart LR
    U([Staff user]) -->|credentials, inputs| UI[Compose UI / ViewModels]
    UI -->|requests| D[Domain layer<br/>AuthService, RBAC PolicyCheck,<br/>Validators, ConflictChecker]
    D --> R[Repositories]
    R -->|parameterised DAO calls| DB[(Room + SQLCipher<br/>encrypted DB)]
    R --> A[(Audit log table)]
    KS{{Android Keystore<br/>AES-GCM wrapping key}} -->|unwrap DB passphrase| R
    BIO[[BiometricPrompt]] --> D
    subgraph TB1 [Trust boundary: app sandbox]
      UI
      D
      R
      DB
      A
    end
    subgraph TB2 [Trust boundary: secure hardware TEE/StrongBox]
      KS
    end
    CI[GitHub Actions CI<br/>signing secrets] -.->|signed APK| U
    CLOUD[(Cloud service<br/>R4 investigation only)] -.->|TLS| R
```

**Trust boundaries:** user ↔ app (input), app sandbox ↔ other apps and OS (IPC, backups, screenshots), app ↔ secure hardware (keys), developer ↔ CI (supply chain), device ↔ cloud (future).

## 2. STRIDE analysis

| ID | STRIDE | Element | Threat | L | I | Risk | Mitigation | Req | Release | Top 10 |
|---|---|---|---|---|---|---|---|---|---|---|
| T01 | **S**poofing | Login | Password guessing or credential stuffing against staff accounts | 2 | 3 | 6 | PBKDF2 hashing, 15-char policy and blocklist, lockout after 5 attempts | SR-01–03 | R1 | M3 |
| T02 | Spoofing | Shared device | Next user acts under the previous user's session | 3 | 3 | **9** | 5-minute inactivity lock, logout clears state, biometric re-auth bound to user | SR-04, FR-10 | R2–R3 | M3 |
| T03 | **T**ampering | Care records | Clinician silently alters or deletes a historic note | 1 | 3 | 3 | Versioned append-only notes, audit entries, no delete DAO | US-15, SR-18 | R3 | — |
| T04 | Tampering | Input fields | SQL injection via search or form fields | 2 | 3 | 6 | Room parameterised queries only; validation; no `rawQuery` with concatenation | SR-08, SR-09 | R1 | M4 |
| T05 | Tampering | APK | Repackaged app with RBAC checks patched out | 1 | 3 | 3 | Signing, R8 obfuscation, signature/integrity check, root detection | SR-15, SR-16 | R4 | M7, M8 |
| T06 | **R**epudiation | All actions | User denies accessing or changing a record | 2 | 2 | 4 | Audit log with actor, action, entity, timestamp, outcome; append-only | FR-09, SR-18 | R2 | — |
| T07 | **I**nformation disclosure | DB file | Lost device or rooted phone: DB copied and read | 2 | 3 | 6 | SQLCipher AES-256; passphrase wrapped by Keystore key (non-exportable) | SR-06 | R3 | M9 |
| T08 | Information disclosure | Backups | `adb backup` or cloud auto-backup exports patient data | 2 | 3 | 6 | `allowBackup=false`, data extraction rules | SR-11 | R1 | M9 |
| T09 | Information disclosure | Logs | Patient data or passwords written to Logcat | 3 | 2 | 6 | No PII in logs; release log tree is a no-op; lint check | SR-10 | R1 | M6 |
| T10 | Information disclosure | UI | Screenshots or recent-apps thumbnail reveal patient screens | 2 | 2 | 4 | `FLAG_SECURE` on sensitive screens | SR-12 | R3 | M6 |
| T11 | Information disclosure | Insider | Receptionist or Admin reads clinical notes | 2 | 3 | 6 | Repository-level RBAC and need-to-know care-team filter; denials audited | SR-05 | R2 | M3 |
| T12 | Information disclosure | Source code / CI | Signing key or secrets committed to GitHub | 2 | 3 | 6 | `.gitignore` for keystores and secrets; keys only in GitHub Secrets; secret scanning | SR-15 | R0, R4 | M1 |
| T13 | **D**enial of service | Accounts | Attacker deliberately locks out clinicians | 2 | 2 | 4 | Time-limited lockout (15 min, not permanent); Admin unlock; audited | SR-03 | R1 | — |
| T14 | Denial of service | Data availability | Device loss means data loss (no backup) | 2 | 2 | 4 | **Accepted residual risk** for prototype; cloud sync evaluated in R4 | OR-05 | R4 | — |
| T15 | **E**levation of privilege | Navigation / IPC | Direct deep link or exported activity bypasses role checks | 2 | 3 | 6 | Single exported launcher activity; checks in domain layer, not only UI | SR-05, SR-13 | R2 | M8 |
| T16 | Elevation of privilege | Dependencies | Vulnerable third-party library | 2 | 2 | 4 | Minimal dependencies; Dependabot / dependency scan in CI | SR-17 | R4 | M2 |

**Highest risks (score ≥ 6) drive build priority:** T02, T01, T04, T07, T08, T09, T11, T12, T15.

## 3. Residual risks (carried into evaluation)
- **Rooted device + runtime hooking (Frida):** an attacker with root during an unlocked session can read memory. Root detection only warns and can be bypassed. **Demonstrated in R4:** on a rooted emulator, Frida 17.31.1 hooked `PolicyCheck.scopeFor` so a Receptionist could read care records and write a care note (evidence `docs/evidence/R4/12-frida-bypass-terminal.png`, `12a`, `12b`). The audit log recorded the Receptionist's `CARE_RECORD_CREATE` (`12c`), but the reads left no trace because reads are not audited. Without Frida the control holds (`12d`). Risk accepted for the local-only prototype; see `docs/testing/R4-test-results.md`.
- **No server-side enforcement:** all controls are client-side until a backend exists. The Frida result above shows why: the mitigation is server-side authorisation plus app attestation (Play Integrity / App Check), set out in `docs/R4-deployment/cloud-evaluation.md` §4.
- **Biometrics prove device-enrolled finger, not identity:** would be mitigated by binding to the user who last authenticated with a password. Biometric unlock (US-19) was descoped in R3, so this risk does not arise in the prototype; password login is the only way in.
- **No break-glass access:** in an emergency a clinician outside the care team cannot view a record; documented trade-off of need-to-know versus availability.
