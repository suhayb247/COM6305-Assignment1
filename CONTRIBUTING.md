# Contributing

This project follows a lightweight, security-focused version of a professional GitHub workflow. `main` is protected: every change reaches it through a pull request that passes CI.

## Workflow

1. **Issue first.** Each user story (US-01 to US-20) is a GitHub issue in its release milestone (R0 to R4).
2. **Branch per change**, named by type and scope, for example `feature/US-15-care-records`, `fix/ci-signature-check`, `docs/R4-close`.
3. **Pull request into `main`** using the standard description: Summary, Linked issues (`Closes #n`), Changes, Security (SR-xx, threats Txx, misuse cases MUC-xx, MASVS area), Testing, Evidence, Release.
4. **CI must pass** (`Unit tests, lint and debug build`) and the branch must be up to date before merging. Direct pushes to `main` are blocked by branch protection.
5. **Release** by tagging `main` as `vMAJOR.0.0-R<n>`. A `v*` tag triggers the signed release build, which verifies the APK signature before publishing.

## Commit messages

[Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/), one line each, imperative mood:

```
<type>(<scope>): <summary>
```

| Type | Use for |
|---|---|
| `feat` | New functionality |
| `fix` | Bug fixes |
| `security` | Changes that implement or harden a security requirement; scope is the SR or US id, e.g. `security(SR-14): block cleartext traffic` |
| `test` | Adding or changing tests |
| `docs` | Documentation and evidence |
| `build` / `ci` | Gradle, dependencies, GitHub Actions |
| `chore` | Housekeeping that changes no behaviour |

**Known exceptions.** A few early commits predate this convention or slipped past it (`Initial commit`, `initial android project scaffold`, `add issue-creation script for user stories`, `added evidence`, `passed pipeline check added evidence`, `github changes`). They are left as they are rather than rewritten, because rewriting history would change every later commit hash and break the release tags, pull request links and evidence references. Branch protection and this guide were added to prevent repeats.

## Security rules for contributors

- Never commit keystores, signing passwords, `local.properties`, `.env` or other secrets (`.gitignore` blocks the common ones; signing material lives only in GitHub Secrets).
- No logging of any kind in app code: the `checkNoLogging` build task fails the build.
- Authorisation checks belong in the domain/repository layer (`PolicyCheck`), never only in the UI.
- Use synthetic data only. Report vulnerabilities privately as described in `SECURITY.md`.
