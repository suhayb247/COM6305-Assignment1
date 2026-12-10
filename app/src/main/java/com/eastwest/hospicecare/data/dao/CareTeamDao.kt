package com.eastwest.hospicecare.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.CareTeamMember
import kotlinx.coroutines.flow.Flow

/**
 * Care-team assignments (US-04). Every value is bound with a :placeholder (SR-08).
 * RBAC is not checked here; PatientRepository calls PolicyCheck first.
 */
@Dao
interface CareTeamDao {

    // IGNORE: adding someone already on the team is harmless and changes nothing.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(member: CareTeam)

    /**
     * Takes someone off a patient's team. This deletes the link row only, never a
     * patient or staff record (agreed design decision: an assignment change).
     */
    @Query("DELETE FROM care_team WHERE patientId = :patientId AND staffId = :staffId")
    suspend fun remove(patientId: String, staffId: String)

    /** PolicyCheck uses this for every care-team-scoped (T) permission. */
    @Query("SELECT EXISTS(SELECT 1 FROM care_team WHERE patientId = :patientId AND staffId = :staffId)")
    suspend fun isMember(patientId: String, staffId: String): Boolean

    /** The team for one patient, with only name and role from the staff table. */
    @Query(
        """
        SELECT staff.id AS staffId, staff.displayName AS displayName, staff.role AS role
        FROM care_team JOIN staff ON staff.id = care_team.staffId
        WHERE care_team.patientId = :patientId
        ORDER BY staff.displayName
        """,
    )
    fun observeMembers(patientId: String): Flow<List<CareTeamMember>>
}
