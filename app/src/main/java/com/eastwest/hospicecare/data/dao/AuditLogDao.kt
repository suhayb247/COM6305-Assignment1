package com.eastwest.hospicecare.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.eastwest.hospicecare.data.entity.AuditActor
import com.eastwest.hospicecare.data.entity.AuditLog
import com.eastwest.hospicecare.data.entity.AuditRow
import kotlinx.coroutines.flow.Flow

/**
 * The audit trail, APPEND-ONLY (SR-18, MUC-08).
 *
 * This interface has one way in (insert) and read queries only. There is no
 * @Update, @Delete, @Upsert or UPDATE/DELETE query, so no code in the app can
 * change or remove an entry; AuditLogDaoAppendOnlyTest fails the build if one is
 * added. Insert uses ABORT, not REPLACE: REPLACE deletes the old row first, which
 * would let a write with a reused id overwrite history.
 *
 * RBAC is not checked here. AuditLogger writes; AuditRepository checks AUDIT_READ
 * before any read.
 */
@Dao
interface AuditLogDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entry: AuditLog)

    /**
     * Newest first, optionally only one action and/or one actor (null = any).
     * The actor's name comes from staff with a LEFT JOIN, so rows with no actor
     * (failed login, unknown user) still appear. [limit] keeps the screen fast on
     * a long trail; the filters reach older rows.
     */
    @Query(
        """
        SELECT audit_log.id, audit_log.timestamp, audit_log.actorId, staff.displayName AS actorName,
               audit_log.action, audit_log.entityType, audit_log.entityId, audit_log.outcome
        FROM audit_log LEFT JOIN staff ON staff.id = audit_log.actorId
        WHERE (:action IS NULL OR audit_log.action = :action)
          AND (:actorId IS NULL OR audit_log.actorId = :actorId)
        ORDER BY audit_log.timestamp DESC, audit_log.id DESC
        LIMIT :limit
        """,
    )
    fun observe(action: String?, actorId: String?, limit: Int): Flow<List<AuditRow>>

    /** Every action code that occurs, for the "filter by action" list. */
    @Query("SELECT DISTINCT action FROM audit_log ORDER BY action")
    fun observeActions(): Flow<List<String>>

    /** Everyone who appears as an actor, for the "filter by actor" list. */
    @Query(
        """
        SELECT DISTINCT audit_log.actorId AS id, staff.displayName AS name
        FROM audit_log LEFT JOIN staff ON staff.id = audit_log.actorId
        WHERE audit_log.actorId IS NOT NULL
        ORDER BY name
        """,
    )
    fun observeActors(): Flow<List<AuditActor>>
}
