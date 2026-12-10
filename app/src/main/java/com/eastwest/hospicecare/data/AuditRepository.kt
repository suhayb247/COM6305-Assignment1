package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.dao.AuditLogDao
import com.eastwest.hospicecare.data.entity.AuditActor
import com.eastwest.hospicecare.data.entity.AuditRow
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.orThrow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/**
 * Reading the audit trail (US-18). Administrator only: every function checks
 * AUDIT_READ first, so another role is refused here even if it reached the
 * screen, and that refusal is itself audited by PolicyCheck.
 *
 * Read-only on purpose. Writing is AuditLogger's job, and there is nothing that
 * changes or removes an entry.
 */
class AuditRepository(
    private val auditLogDao: AuditLogDao,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
) {

    private suspend fun requireAuditRead() =
        policy.require(sessionManager.current.value, Permission.AUDIT_READ).orThrow()

    /** Newest first. [action] and [actorId] narrow the list; null means "any". */
    fun observe(action: String? = null, actorId: String? = null): Flow<List<AuditRow>> = flow {
        requireAuditRead()
        emitAll(auditLogDao.observe(action, actorId, MAX_ROWS))
    }

    fun observeActions(): Flow<List<String>> = flow {
        requireAuditRead()
        emitAll(auditLogDao.observeActions())
    }

    fun observeActors(): Flow<List<AuditActor>> = flow {
        requireAuditRead()
        emitAll(auditLogDao.observeActors())
    }

    companion object {
        /** The newest rows shown at once. Older ones are reached with the filters. */
        const val MAX_ROWS = 500
    }
}
