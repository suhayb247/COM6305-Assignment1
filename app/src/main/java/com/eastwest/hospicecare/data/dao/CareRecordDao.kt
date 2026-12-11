package com.eastwest.hospicecare.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.eastwest.hospicecare.data.entity.CareRecord
import com.eastwest.hospicecare.data.entity.CareRecordRow
import com.eastwest.hospicecare.data.entity.CareRecordType
import kotlinx.coroutines.flow.Flow

/**
 * Care record table access (US-14, US-15, US-16).
 *
 * INSERT AND READ ONLY: there is no @Update, no @Delete and no SQL that changes a
 * row, so an earlier version cannot be altered or removed through the app
 * (US-15, threat T03, MUC-08). CareRecordDaoAppendOnlyTest fails if one is added.
 *
 * Every value is bound with a :placeholder (SR-08). RBAC is not checked here;
 * CareRecordRepository calls PolicyCheck first.
 *
 * "Latest version" = a row that no other row supersedes (NOT EXISTS a successor).
 */
@Dao
interface CareRecordDao {

    // ABORT: a duplicate id, or a second row superseding the same version (the
    // unique index), fails instead of silently replacing anything.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(record: CareRecord)

    @Query("SELECT * FROM care_record WHERE id = :id")
    suspend fun findById(id: String): CareRecord?

    /** The id of the version that replaced [id], or null if [id] is the latest. */
    @Query("SELECT id FROM care_record WHERE supersedesId = :id")
    suspend fun findSuccessorId(id: String): String?

    @Query("SELECT $ROW_COLUMNS $ROW_FROM WHERE r.id = :id")
    suspend fun findRow(id: String): CareRecordRow?

    /**
     * The timeline (US-14): the latest version of every observation, symptom and
     * note for one patient, newest first. The care plan has its own screen, so it
     * is left out. [type] null means all three types.
     */
    @Query(
        """
        SELECT $ROW_COLUMNS $ROW_FROM
        WHERE r.patientId = :patientId
          AND r.type != 'CARE_PLAN'
          AND (:type IS NULL OR r.type = :type)
          AND NOT EXISTS (SELECT 1 FROM care_record n WHERE n.supersedesId = r.id)
        ORDER BY r.createdAt DESC, r.version DESC
        """,
    )
    fun observeTimeline(patientId: String, type: CareRecordType?): Flow<List<CareRecordRow>>

    /** The current care plan (US-16): its latest version, or null if none has been written. */
    @Query(
        """
        SELECT $ROW_COLUMNS $ROW_FROM
        WHERE r.patientId = :patientId AND r.type = 'CARE_PLAN'
          AND NOT EXISTS (SELECT 1 FROM care_record n WHERE n.supersedesId = r.id)
        """,
    )
    suspend fun findCurrentCarePlan(patientId: String): CareRecordRow?

    /**
     * Adds [amendment] only if the version it supersedes is still the latest, as
     * ONE transaction: nobody can slip a version in between the check and the
     * insert. Returns false (and writes nothing) if someone else amended first.
     * The unique index on supersedesId is a second, independent guard.
     *
     * A default method, so the in-memory test DAO runs this same logic.
     */
    @Transaction
    suspend fun insertAmendment(amendment: CareRecord): Boolean {
        val previousId = requireNotNull(amendment.supersedesId) { "an amendment must supersede a version" }
        if (findSuccessorId(previousId) != null) return false
        insert(amendment)
        return true
    }

    companion object {
        // The row plus the author's name and role: only these two staff columns are
        // read. Compile-time constants, not user input.
        const val ROW_COLUMNS =
            "r.id, r.patientId, r.authorId, s.displayName AS authorName, s.role AS authorRole, " +
                "r.type, r.content, r.painScore, r.version, r.supersedesId, r.createdAt"
        const val ROW_FROM = "FROM care_record r JOIN staff s ON s.id = r.authorId"
    }
}
