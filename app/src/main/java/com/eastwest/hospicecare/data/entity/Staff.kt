package com.eastwest.hospicecare.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A staff account (STAFF in the data model).
 *
 * Unique indexes on username and email make the database itself refuse duplicates.
 * Because both columns use NOCASE collation, "J.Smith" and "j.smith" count as the
 * same username (US-08: usernames unique, case-insensitive).
 *
 * The password is never stored, only [passwordHash] and its per-user [salt]
 * (PBKDF2, written by PasswordHasher in US-01). Both hold Base64 text.
 */
@Entity(
    tableName = "staff",
    indices = [
        Index(value = ["username"], unique = true),
        Index(value = ["email"], unique = true),
    ],
)
data class Staff(
    @PrimaryKey val id: String, // random UUID, so IDs cannot be guessed or enumerated
    @ColumnInfo(collate = ColumnInfo.NOCASE) val username: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val email: String,
    val displayName: String,
    val role: Role,
    val status: StaffStatus,
    val passwordHash: String,
    val salt: String,
    val failedAttempts: Int = 0, // consecutive failures, reset on success (US-02)
    val lockedUntil: Long? = null, // epoch millis; null = not locked
    val createdAt: Long, // epoch millis
    val updatedAt: Long, // epoch millis
    val lastLoginAt: Long? = null, // epoch millis; null = never logged in
) {
    // A data class toString() would print every field, including the hash and salt.
    // Overriding it means a stray log line or crash report cannot leak them (SR-10).
    override fun toString(): String = "Staff(id=$id, role=$role, status=$status)"
}

/**
 * A staff account as the staff-management screen shows it (US-08, US-09): no
 * password hash, salt or lockout counters, so those never reach the UI layer.
 */
data class StaffSummary(
    val id: String,
    val username: String,
    val displayName: String,
    val role: Role,
    val status: StaffStatus,
)
