package com.eastwest.hospicecare.audit

import com.eastwest.hospicecare.data.dao.AuditLogDao
import com.eastwest.hospicecare.data.entity.AuditActor
import com.eastwest.hospicecare.data.entity.AuditLog
import com.eastwest.hospicecare.data.entity.AuditRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * In-memory audit_log table. Like the real one it only appends: ids count up
 * from 1, and there is no way to change or remove a row. [staffNames] stands in
 * for the LEFT JOIN on staff (id -> display name).
 */
class FakeAuditLogDao(private val staffNames: (String) -> String? = { null }) : AuditLogDao {
    private val table = MutableStateFlow<List<AuditLog>>(emptyList())

    /** Every row written so far, oldest first. Read-only for tests. */
    val rows: List<AuditLog> get() = table.value

    override suspend fun insert(entry: AuditLog) =
        table.update { it + entry.copy(id = it.size + 1L) }

    override fun observe(action: String?, actorId: String?, limit: Int): Flow<List<AuditRow>> = table.map { all ->
        all.filter { (action == null || it.action == action) && (actorId == null || it.actorId == actorId) }
            .sortedWith(compareByDescending<AuditLog> { it.timestamp }.thenByDescending { it.id })
            .take(limit)
            .map { AuditRow(it.id, it.timestamp, it.actorId, it.actorId?.let(staffNames), it.action, it.entityType, it.entityId, it.outcome) }
    }

    override fun observeActions(): Flow<List<String>> = table.map { all -> all.map { it.action }.distinct().sorted() }

    override fun observeActors(): Flow<List<AuditActor>> = table.map { all ->
        all.mapNotNull { it.actorId }.distinct().map { AuditActor(it, staffNames(it)) }.sortedBy { it.name }
    }
}
