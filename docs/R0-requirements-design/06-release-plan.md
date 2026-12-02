# R0.6 Release Plan and Roadmap

**Workflow:** one GitHub Issue per user story, a Milestone per release, a feature branch per issue (`feature/US-03-register-patient`), a pull request into `main` that references the issue (`Closes #n`), and a tagged GitHub Release at each milestone.
**Commit style:** Conventional Commits (`feat:`, `fix:`, `test:`, `docs:`, `chore:`, `security:`).

| Release | Tag | Target date | Scope (user stories) | Security focus | Exit criteria |
|---|---|---|---|---|---|
| **R0: Requirements and Secure Design** | `v0.0.0-R0` | 3 Dec 2026 | Requirements, user stories, misuse cases, STRIDE, RBAC, architecture, release plan | Threat model drives priorities | All R0 docs in `docs/R0-requirements-design`; issues and milestones created |
| **R1: Patient Registration and Basic Security** | `v1.0.0-R1` | 6 Dec 2026 | US-01, US-02, US-03, US-04 (list), US-05, US-06 | Password hashing, lockout, validation, parameterised queries, no backup, no logging | Unit tests for validators and hasher pass; manual login and registration test recorded |
| **R2: Appointments and Core Security** | `v2.0.0-R2` | 9 Dec 2026 | US-07, US-08, US-09, US-10, US-11, US-12, US-13, US-18 (logging) | RBAC in domain layer, care-team scoping, session timeout, audit log | RBAC and conflict unit tests pass; denied-access test evidence |
| **R3: Care Records and Advanced Functionality** | `v3.0.0-R3` | 12 Dec 2026 | US-14, US-15, US-16, US-17, US-18 (viewer), US-19 | SQLCipher + Keystore, versioned notes, FLAG_SECURE, biometric CryptoObject | Extracted DB unreadable; versioning test passes |
| **R4: Advanced Security and Assurance** | `v4.0.0-R4` | 15 Dec 2026 | US-20, hardening, CI/CD, testing and remediation | Signed release in GitHub Actions, R8, root/debug detection, dependency scan, MobSF, Frida, drozer, retest | Test report with defects → fixes → retest; residual risks documented |
| **Submission** | — | 17 Dec 2026 (deadline 18 Dec) | Report (1,500 ± 10% words), video, ZIP, repo link | — | Submission checklist complete |

## Testing strategy (summary; detailed in `docs/testing` from R1)
| Type | White-box / black-box | Tool | When |
|---|---|---|---|
| Unit tests (validators, PolicyCheck, ConflictChecker, PasswordHasher) | White-box | JUnit | R1–R3 |
| UI tests (login, forms, role navigation) | Black-box | Compose UI Test | R2–R3 |
| Static analysis | White-box | Android Lint, detekt, MobSF static | Every PR (CI) + R4 |
| Dynamic analysis | Black-box | MobSF dynamic, Frida, drozer, adb (rooted emulator, Kali) | R4 |
| Manual security test cases | Black-box | Derived from misuse cases MUC-01–08 | R3–R4 |

## Risks to the plan
| Risk | Mitigation |
|---|---|
| 8 GB laptop is slow for the emulator | Test on a physical Android phone over USB; use a rooted emulator only in R4 on the Kali machine |
| SQLCipher integration issues with Room | Spike it early in R3; fallback: Keystore-encrypted sensitive columns, documented as a weaker alternative |
| Scope creep | MoSCoW: "Should" items (US-19, US-20) drop first; all pass-threshold items are protected |
