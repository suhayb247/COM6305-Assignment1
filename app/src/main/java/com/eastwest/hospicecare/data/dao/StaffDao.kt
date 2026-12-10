package com.eastwest.hospicecare.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.eastwest.hospicecare.data.entity.CareTeamMember
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffSummary
import kotlinx.coroutines.flow.Flow

/**
 * Staff table access. Every query binds values with :name placeholders, which
 * Room compiles to SQLite bound parameters. User input is never pasted into the
 * SQL text, so `' OR 1=1 --` is treated as a literal username (SR-08, MUC-04).
 *
 * Functions are `suspend`: Room runs them off the main thread, and Room refuses
 * main-thread database access by default.
 */
@Dao
interface StaffDao {

    // ABORT: inserting a duplicate username/email throws instead of silently
    // overwriting an existing account (REPLACE would delete and re-create the row).
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(staff: Staff)

    @Update
    suspend fun update(staff: Staff)

    @Query("SELECT * FROM staff WHERE id = :id")
    suspend fun findById(id: String): Staff?

    // The column's NOCASE collation makes this match regardless of letter case (US-01).
    @Query("SELECT * FROM staff WHERE username = :username LIMIT 1")
    suspend fun findByUsername(username: String): Staff?

    // NOCASE collation again: "A@Example.org" and "a@example.org" are the same email.
    @Query("SELECT * FROM staff WHERE email = :email LIMIT 1")
    suspend fun findByEmail(email: String): Staff?

    /** Every account, for the Admin's staff list. Live, so disabling updates the list. */
    @Query("SELECT id, username, displayName, role, status FROM staff ORDER BY displayName")
    fun observeSummaries(): Flow<List<StaffSummary>>

    // Used once on first launch to decide whether to seed the synthetic admin account.
    @Query("SELECT COUNT(*) FROM staff")
    suspend fun count(): Int

    /**
     * Staff who can be put on a care team: active Clinicians, Nurses and HCAs.
     * Returns only id, name and role (no username, email or password fields), the
     * minimum needed to pick a team member. The role and status values are fixed
     * text in the SQL, not user input.
     */
    @Query(
        """
        SELECT id AS staffId, displayName, role FROM staff
        WHERE status = 'ACTIVE' AND role IN ('CLINICIAN', 'NURSE', 'HCA')
        ORDER BY displayName
        """,
    )
    suspend fun findAssignable(): List<CareTeamMember>
}
