# Security Policy

HospiceCare is a university prototype (COM6305, Leeds Trinity University) that handles **synthetic data only**. It is not deployed and must not be used with real patient data.

## Supported versions

| Version | Supported |
|---|---|
| `v4.0.0-R4` (latest release) | Yes |
| Earlier tags (R0–R3, release candidates) | No |

## Reporting a vulnerability

Please do **not** open a public issue for a security problem. Report it privately through GitHub's **Report a vulnerability** button on the repository's Security tab (private vulnerability reporting), with:

- the affected version or commit
- steps to reproduce
- the impact you expect (for example, which role can access which data)

Reports are acknowledged within 7 days.

## Security design and known limitations

- Security requirements (SR-01 to SR-18) and their OWASP MASVS / Mobile Top 10 mapping: `docs/R0-requirements-design/01-requirements.md`
- Controls mapped to implementation and tests: `docs/R4-deployment/security-controls.md`
- Threat model and residual risks: `docs/R0-requirements-design/03-threat-model.md`
- Latest security testing (MobSF, Frida, adb): `docs/testing/R4-test-results.md`

Known, accepted limitation: access control is enforced on the device, so an attacker with root access and runtime instrumentation (for example Frida) can bypass it. Production use would require server-side authorisation and app attestation (`docs/R4-deployment/cloud-evaluation.md`).
