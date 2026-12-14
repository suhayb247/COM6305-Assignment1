package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.audit.FakeAuditLogDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * A SessionManager for tests that are not about the timeout. Its clock never
 * moves (now = 0), and nobody runs watchInactivity, so a session never times out
 * however long the test takes. Unconfined runs the logout audit write at once.
 */
fun testSessionManager(audit: AuditLogger = AuditLogger(FakeAuditLogDao(), MutableClock())) =
    SessionManager({ audit }, CoroutineScope(Dispatchers.Unconfined), now = { 0L })
