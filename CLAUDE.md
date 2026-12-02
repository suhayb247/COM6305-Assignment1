# Project context

HospiceCare: COM6305 Secure Development and Deployment assessment (due 18 Dec 2026). Kotlin + Jetpack Compose + Room Android app for a hospice. **Synthetic data only.**

## Read first
The design is fixed in `docs/R0-requirements-design/`. Build to it; do not invent new requirements.
- `01-requirements.md`: FR-xx / SR-xx IDs
- `02-user-stories-misuse-cases.md`: US-xx acceptance criteria (turn these into tests)
- `04-rbac-matrix.md`: roles and permissions
- `05-architecture-data-model.md`: layers, Room entities, crypto design
- `06-release-plan.md`: which stories belong to which release

## Rules
- Architecture: `ui/` (Compose + ViewModels), `domain/` (AuthService, SessionManager, PolicyCheck, Validators, ConflictChecker), `data/` (Room entities, DAOs, repositories), `security/`, `audit/`. Manual DI via `AppContainer`.
- **RBAC is enforced in the domain/repository layer**, never only in the UI.
- Room DAOs only; no string-concatenated SQL.
- Never log patient data, passwords, keys or tokens.
- Do not use `androidx.security:security-crypto` (deprecated). Use Android Keystore + javax.crypto.
- Passwords: PBKDF2WithHmacSHA256, per-user salt, constant-time compare.
- Keep dependencies minimal; explain every new dependency.
- Small, focused changes. Commit messages: Conventional Commits with the story ID, e.g. `feat(US-03): patient registration form`.
- Explain non-obvious code: the student must be able to explain every line in a demo.
- Low-RAM machine (8 GB): prefer `./gradlew :app:testDebugUnitTest` and `assembleDebug` over repeated full builds.
