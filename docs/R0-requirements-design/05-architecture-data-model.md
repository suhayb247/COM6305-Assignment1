# R0.5 Architecture, Data Model and Security Design

## 1. Architecture

**Pattern:** MVVM with a domain layer and a repository layer (Android recommended app architecture). Single Activity with Compose Navigation.

```
ui/            Compose screens + ViewModels (state only, no business rules)
domain/        AuthService, SessionManager, PolicyCheck (RBAC), Validators, ConflictChecker
data/          Repositories, Room entities, DAOs, AppDatabase (SQLCipher)
security/      KeyManager (Keystore), PasswordHasher (PBKDF2), IntegrityChecker
audit/         AuditLogger (append-only)
```

**Why this split matters for security:** every repository call passes through `PolicyCheck` in the domain layer, so a hidden button, a deep link or a test harness cannot bypass authorisation (T11, T15).

**Dependency injection:** manual (an `AppContainer`) to keep the dependency count and attack surface low. Hilt was considered and rejected for project size.

## 2. Data model (Room)

```mermaid
erDiagram
    STAFF ||--o{ CARE_TEAM : "member of"
    PATIENT ||--o{ CARE_TEAM : "cared for by"
    PATIENT ||--o{ NEXT_OF_KIN : has
    PATIENT ||--o{ APPOINTMENT : has
    STAFF ||--o{ APPOINTMENT : "assigned to"
    APPOINTMENT ||--o| VISIT : "results in"
    PATIENT ||--o{ CARE_RECORD : has
    STAFF ||--o{ CARE_RECORD : authors
    CARE_RECORD |o--o| CARE_RECORD : supersedes
    STAFF ||--o{ AUDIT_LOG : "acts in"

    STAFF {
        string id PK "UUID"
        string username UK
        string email UK
        string displayName
        string role "ADMIN|CLINICIAN|NURSE|HCA|RECEPTIONIST"
        string status "ACTIVE|DISABLED|LOCKED"
        string passwordHash
        string salt
        int failedAttempts
        long lockedUntil
        long createdAt
        long updatedAt
        long lastLoginAt
    }
    PATIENT {
        string id PK "UUID"
        string hospiceNumber UK
        string nhsFormatNumber UK "synthetic, mod-11 valid"
        string firstName
        string lastName
        long dateOfBirth
        string phone
        string address
        long referralDate
        long admissionDate
        string status "ACTIVE|DISCHARGED|DECEASED"
        long createdAt
        long updatedAt
    }
    NEXT_OF_KIN {
        string id PK
        string patientId FK
        string name
        string relationship
        string phone
    }
    CARE_TEAM {
        string patientId PK,FK
        string staffId PK,FK
    }
    APPOINTMENT {
        string id PK
        string patientId FK
        string staffId FK
        long startTime
        long endTime
        string type
        string location
        string status "BOOKED|COMPLETED|CANCELLED"
        string createdBy FK
    }
    VISIT {
        string id PK
        string appointmentId FK
        long checkIn
        long checkOut
        string outcome
    }
    CARE_RECORD {
        string id PK
        string patientId FK
        string authorId FK
        string type "OBSERVATION|SYMPTOM|NOTE|CARE_PLAN"
        string content
        int painScore "0-10 nullable"
        int version
        string supersedesId FK
        long createdAt
    }
    AUDIT_LOG {
        long id PK
        long timestamp
        string actorId
        string action
        string entityType
        string entityId
        string outcome "SUCCESS|DENIED|FAILED"
    }
```

**Conflict detection rule (US-12):** a booking clashes when it shares a `staffId` **or** a `patientId` with a non-cancelled appointment and `new.start < existing.end AND new.end > existing.start`. Implemented as one parameterised DAO query plus a unit-tested `ConflictChecker`.

## 3. Cryptographic design

| Asset | Protection | Rationale |
|---|---|---|
| Staff passwords | PBKDF2WithHmacSHA256, 16-byte random salt per user, iteration count tuned to roughly 0.5–1 s on test device; constant-time comparison | Built into the JDK (no extra dependency). Argon2id is stronger against GPU attack but needs a native library; trade-off documented |
| Database | SQLCipher for Android (AES-256) via Room `SupportFactory` / `SupportOpenHelperFactory` | Whole-database encryption covers every table, including indexes and journals |
| DB passphrase | 32 random bytes (`SecureRandom`), encrypted with AES-256-GCM using a non-exportable Keystore key (`setIsStrongBoxBacked(true)` where available); ciphertext and IV stored in app-private storage | The key never leaves secure hardware, so a copied file is useless off-device |
| Biometric unlock | Keystore key with `setUserAuthenticationRequired(true)` and `BIOMETRIC_STRONG`; `CryptoObject` passed to `BiometricPrompt` | Ties the biometric to a cryptographic operation rather than a boolean callback, which resists Frida hooking of `onAuthenticationSucceeded` |
| Session | In-memory session object only; no tokens persisted | Nothing to steal from storage |

**Deliberately not used:** `androidx.security:security-crypto` (`EncryptedSharedPreferences`, `MasterKey`). Google has deprecated it and will ship no further versions; the replacement is the platform Keystore with `javax.crypto`.

## 4. Platform hardening checklist
- `android:allowBackup="false"` plus `dataExtractionRules` excluding everything
- Network Security Config: `cleartextTrafficPermitted="false"`
- Only `MainActivity` exported
- `FLAG_SECURE` on patient and care screens
- Release: `isMinifyEnabled = true`, `isDebuggable = false`, signed in CI
- No secrets in `BuildConfig`, resources or source
