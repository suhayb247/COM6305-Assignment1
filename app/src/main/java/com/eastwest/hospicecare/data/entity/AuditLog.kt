package com.eastwest.hospicecare.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** The result of an audited action (AUDIT_LOG.outcome in 05-architecture-data-model.md). */
enum class AuditOutcome {
    /** The action happened. */
    SUCCESS,

    /** PolicyCheck (or a lock or disabled account) refused it. */
    DENIED,

    /** It was attempted and did not work, for example a wrong password. */
    FAILED,
}

/**
 * What kind of record [AuditLog.entityId] points at. A fixed set, so no free text gets in.
 * DEVICE (SR-16): the entity is not a record but the failed integrity checks, as
 * IntegrityIssue codes such as "ROOTED,EMULATOR". Stored as text, so adding a value
 * needs no database migration.
 */
enum class AuditEntityType { STAFF, PATIENT, CARE_TEAM, APPOINTMENT, VISIT, AUDIT_LOG, CARE_RECORD, DEVICE }

/**
 * One row of the audit trail (AUDIT_LOG in the data model, US-18, FR-09, SR-18).
 *
 * The columns are exactly the ones in the R0 data model. What is NOT here matters
 * as much: no names, phone numbers, NHS numbers, usernames, passwords or clinical
 * text, only IDs and codes. Anyone who can read this table learns who touched which
 * record and when, never what the record says.
 *
 * - [id] is autoGenerate, so rows are numbered in the order they were written.
 * - [actorId] is the staff ID of the user, or null when nobody is logged in yet
 *   (a failed login for an unknown username: the typed username is NOT stored,
 *   because people sometimes type their password into the username box).
 * - [action] is a code: an AuditAction name (e.g. "LOGIN") or, for a refused
 *   access, the Permission name (e.g. "PATIENT_READ"). AuditLogger only accepts
 *   those two enums, so it can never be free text.
 * - No foreign key to staff: an audit row must never block, or be blocked by,
 *   any other table, and actorId may be null.
 *
 * There is no update or delete anywhere for this table (see AuditLogDao).
 */
@Entity(
    tableName = "audit_log",
    // The viewer sorts by time and filters by action and by actor.
    indices = [Index("timestamp"), Index("actorId"), Index("action")],
)
data class AuditLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Epoch milliseconds from the device clock. */
    val timestamp: Long,
    val actorId: String?,
    val action: String,
    val entityType: AuditEntityType?,
    val entityId: String?,
    val outcome: AuditOutcome,
)

/** An audit row for the viewer, with the actor's display name looked up from staff. */
data class AuditRow(
    val id: Long,
    val timestamp: Long,
    val actorId: String?,
    /** Null when there is no actor, or the ID matches no staff account. */
    val actorName: String?,
    val action: String,
    val entityType: AuditEntityType?,
    val entityId: String?,
    val outcome: AuditOutcome,
)

/** One choice in the viewer's "filter by actor" list. */
data class AuditActor(val id: String, val name: String?)
