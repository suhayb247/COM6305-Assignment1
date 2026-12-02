#!/usr/bin/env bash
# Creates one GitHub issue per user story (US-01..US-20), assigned to its release milestone.
# Usage (from the repo folder):  bash tools/create-issues.sh
# Requires: GitHub CLI (gh) logged in -> gh auth login
set -euo pipefail

R0="R0: Requirements and Secure Design"
R1="R1: Patient Registration and Basic Security"
R2="R2: Appointments and Core Security"
R3="R3: Care Records and Advanced Functionality"
R4="R4: Advanced Security and Assurance"
DOC="See docs/R0-requirements-design/02-user-stories-misuse-cases.md for full acceptance criteria."

gh label create "user-story" --color 1D76DB --force >/dev/null
gh label create "security"   --color B60205 --force >/dev/null

mk() { # $1 title, $2 milestone, $3 labels, $4 body
  gh issue create --title "$1" --milestone "$2" --label "$3" --body "$4

$DOC"
}

mk "US-01 Log in with username and password" "$R1" "user-story,security" "As a staff member, I want to log in with my work username and password so that only I can access my permitted functions. (FR-03, SR-01)"
mk "US-02 Lock account after repeated failed logins" "$R1" "user-story,security" "Lock for 15 min after 5 consecutive failures; generic error message; audited. (SR-03)"
mk "US-03 Register a patient" "$R1" "user-story" "As a receptionist, I want to register a patient with identifiers, contact details, next of kin and referral/admission dates. (FR-01)"
mk "US-04 View patients on a need-to-know basis" "$R1" "user-story,security" "Clinical roles see only care-team patients; receptionist sees demographics only. (FR-01, FR-03)"
mk "US-05 Update or archive a patient" "$R1" "user-story" "Update contact/next of kin; archive (never delete) discharged or deceased patients. (FR-01, LR-07)"
mk "US-06 Validate all inputs" "$R1" "user-story,security" "Field-level validation (names, UK phone, email, dates, mod-11 NHS-format number); Save disabled until valid. (FR-06, SR-09)"
mk "US-07 Session timeout and logout" "$R2" "user-story,security" "Lock after 5 min inactivity; logout clears session. (SR-04)"
mk "US-08 Create staff accounts" "$R2" "user-story" "Admin creates accounts with unique ID, username/email, role, timestamps. (FR-02)"
mk "US-09 Disable a staff account" "$R2" "user-story,security" "Admin disables leavers immediately; audited; cannot disable self. (FR-02, OR-03)"
mk "US-10 Enforce role permissions (RBAC)" "$R2" "user-story,security" "Every action checked against the RBAC matrix in the domain layer; denials audited. (FR-03, SR-05)"
mk "US-11 Book an appointment" "$R2" "user-story" "Book patient + staff + start/end + type + location. (FR-04)"
mk "US-12 Detect scheduling conflicts" "$R2" "user-story" "Block overlapping bookings for same staff or patient; back-to-back allowed. (FR-04)"
mk "US-13 Record a visit" "$R2" "user-story" "Check in/out of a visit linked to its appointment. (FR-04)"
mk "US-14 Record observations and symptoms" "$R3" "user-story" "Nurse/HCA record observations (pain 0-10 etc.) for assigned patients. (FR-05)"
mk "US-15 Versioned care note amendments" "$R3" "user-story,security" "Edits create a new version; history retained. (FR-05, integrity)"
mk "US-16 Manage the care plan" "$R3" "user-story,security" "Clinician-only edit; nurse/HCA read; no access for receptionist/admin. (FR-05, ER-01)"
mk "US-17 Encrypt the database at rest" "$R3" "user-story,security" "SQLCipher + Keystore-wrapped passphrase; extracted DB unreadable. (FR-07, SR-06)"
mk "US-18 Append-only audit trail and viewer" "$R2" "user-story,security" "Audit actor/action/entity/outcome/time, no clinical text, no edit/delete; admin viewer. (FR-09, SR-18)"
mk "US-19 Biometric unlock" "$R3" "user-story,security" "BiometricPrompt BIOMETRIC_STRONG with Keystore CryptoObject; password after restart. (FR-10)"
mk "US-20 Cloud service investigation" "$R4" "user-story" "Evaluate Firebase / Azure / hospice-hosted API against UK GDPR, DSPT, residency, cost. (FR-08)"

echo "Done: 20 issues created."
