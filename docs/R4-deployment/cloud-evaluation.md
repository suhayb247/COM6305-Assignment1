# R4: Cloud Service Investigation (US-20, FR-08)

**Requirement:** FR-08 asks the app to *integrate with, or investigate*, a cloud service such as hosted storage, authentication, a database or an API. This release **investigates** the options and documents a decision. The prototype deliberately stays local-only; this document explains why and what a production deployment should use.

**Status:** Investigation complete. No cloud service integrated (by decision, see §5).

---

## 1. Why a cloud service would be needed

The R0–R4 app keeps all data in an encrypted on-device database. That is safe and works offline, but it leaves four gaps that only a backend can close:

| Gap in the local-only prototype | Source | What a backend adds |
|---|---|---|
| **No shared record:** each device has its own data, so a nurse on a home visit cannot see a note written on the ward device | OR-04, FR-05 | Central record with offline sync |
| **Device loss = data loss:** Android backup is disabled for confidentiality | OR-05, threat T14 | Server-side storage and backups |
| **All access control is client-side:** a rooted device with Frida can bypass `PolicyCheck` (see R4 security testing) | Residual risk in `03-threat-model.md` §3 | Server-side authorisation that a modified app cannot bypass |
| **Staff accounts are per device:** a leaver must be disabled on every device | OR-03 | Central identity with immediate revocation |

So a backend is a security improvement, not just a convenience, but it also brings special category data under a third party, which UK law treats seriously.

## 2. Legal and governance constraints

| Constraint | Effect on the choice |
|---|---|
| **UK GDPR Art. 9:** health data is special category data | Processor must offer strong security (Art. 32) and a data processing agreement (Art. 28). A **DPIA** is required before go-live (Art. 35) |
| **UK GDPR Chapter V, international transfers.** The ICO's 2026 guidance uses a three-step test to identify a *restricted transfer*; one needs UK adequacy regulations, an appropriate safeguard (IDTA, Addendum or BCRs) or an exception (Information Commissioner's Office [ICO], 2026a) | Prefer **UK data residency**. If any personal data, including support access, leaves the UK, a transfer risk assessment and safeguard are needed |
| **NHS public cloud guidance:** NHS and social care organisations may use cloud services for NHS data, hosted in the UK, the EEA or a country the UK deems adequate (NHS Digital, n.d.) | Public cloud is permitted; UK regions are the simplest compliant option |
| **DSPT and the Caldicott Principles** | Provider must support audit, access control and least privilege; the hospice remains data controller |

## 3. Options evaluated

| Criterion | **A. Firebase** (Authentication + Cloud Firestore) | **B. Microsoft Azure** (UK South: App Service API + Azure SQL + Entra ID) | **C. Hospice-hosted API** (on-premises server) | **D. Stay local-only** (current) |
|---|---|---|---|---|
| **Data residency** | Firestore can be placed in `europe-west2` (London) (Firebase, n.d.-b). Each Firebase service has its own data location, so every service used must be checked; Google relies on the UK Extension to the EU-US Data Privacy Framework for transfers to the US (Firebase, n.d.-a) | UK South / UK West regions for compute and database (Microsoft, n.d.) | Fully under hospice control | Data never leaves the device |
| **Transfer risk** | Medium: US-parent processor; any US processing needs the DPF extension or IDTA plus a TRA | Low to medium: UK regions; support access still needs contractual safeguards | None | None |
| **Authentication** | Firebase Auth (email/password, MFA) | Entra ID: SSO with the hospice's existing Microsoft 365 / NHSmail-style accounts, conditional access, MFA | Must be built and maintained | Local PBKDF2 (R1) |
| **Server-side authorisation** | Firestore Security Rules (declarative; per-document checks) | Full server code: reuse the `PolicyCheck` matrix server-side | Full server code | None (client-side only) |
| **Offline home visits** | **Strong:** built-in offline cache and sync | Must be built (e.g. Room as cache plus a sync queue) | Must be built | **Strong:** fully offline |
| **Audit** | Cloud Audit Logs plus app-level audit | Azure Monitor plus app-level audit | Must be built | App-level only (R2) |
| **Effort for this team** | Low to medium | Medium | High (patching, backups, uptime) | None |
| **Ongoing cost** | Usage-based, low at hospice scale | Usage-based, moderate | Hardware and staff time | None |
| **Main risk** | Vendor lock-in; Security Rules are easy to get wrong; US-parent transfer questions | Cost and complexity; misconfiguration of cloud IAM | Single site, no resilience, in-house security burden | Data loss, no sharing, client-side trust |

## 4. Security design required for any backend

Whichever option is chosen, these controls carry the R0–R4 design to the server:

1. **Server-side enforcement of the RBAC matrix** (`04-rbac-matrix.md`): the server must refuse what the client hides. This closes the biggest residual risk found in R4 testing.
2. **TLS 1.2+ only, plus certificate pinning.** The R4 network security config already blocks cleartext and user-installed CAs; a `<pin-set>` for the API host (SPKI hash plus a backup key) is added when the host exists (MASVS-NETWORK-2).
3. **Short-lived access tokens,** kept in memory or wrapped with a Keystore key like the DB passphrase, never in plain preferences.
4. **App attestation** (Play Integrity / Firebase App Check) so the server can refuse repackaged or rooted clients, turning SR-16's "warn" into server-side "refuse" for sensitive calls.
5. **Data minimisation in sync:** only care-team patients are synced to a device (need-to-know, Caldicott Principle 4).
6. **Encryption at rest** on the server (provider-managed keys at minimum, customer-managed keys preferred), with UK-region backups.
7. **DPIA, Art. 28 processor contract, and a transfer risk assessment** if any processing leaves the UK.

## 5. Decision and recommendation

**For this prototype: D, stay local-only.** It is the only option with no international transfer, no processor contract and no DPIA pre-condition, and it satisfies the brief's "investigate" route for FR-08. Its weaknesses (data loss on device loss, no sharing, client-side-only enforcement) are recorded as residual risks (T14 and the Frida finding).

**For production, ranked:**

1. **B. Azure UK South.** UK residency for compute and database, Entra ID gives single sign-on and instant leaver revocation with the hospice's existing staff identities, and the full server-side code means the existing `PolicyCheck` matrix can be reused exactly. Offline sync must be built, which is the main cost.
2. **A. Firebase with Firestore in London.** Fastest to build, with the best offline sync for home visits. Ranked second because of the US-parent transfer questions and because Security Rules duplicate the RBAC logic in a second language, which is a correctness risk for a clinical system.
3. **C. Hospice-hosted.** Maximum control, but a small hospice cannot realistically run a patched, resilient, monitored server; it moves risk rather than reducing it.

Moving from D to B is a future release: server-side RBAC, sync, pinning and App Check, preceded by the DPIA.

## References (APA 7th)

Firebase. (n.d.-a). *Privacy and security in Firebase*. Google. Retrieved December 14, 2026, from https://firebase.google.com/support/privacy

Firebase. (n.d.-b). *Cloud Firestore locations*. Google. Retrieved December 14, 2026, from https://firebase.google.com/docs/firestore/locations

Information Commissioner's Office. (2026a). *A brief guide to international transfers*. https://ico.org.uk/for-organisations/uk-gdpr-guidance-and-resources/international-transfers/international-transfers-a-guide

Microsoft. (n.d.). *United Kingdom Government-Cloud (G-Cloud)*. Microsoft Learn. Retrieved December 14, 2026, from https://learn.microsoft.com/compliance/regulatory/offering-g-cloud-uk

NHS Digital. (n.d.). *NHS and social care data: Off-shoring and the use of public cloud services*. Retrieved December 14, 2026, from https://digital.nhs.uk/data-and-information/looking-after-information/data-security-and-information-governance/nhs-and-social-care-data-off-shoring-and-the-use-of-public-cloud-services
