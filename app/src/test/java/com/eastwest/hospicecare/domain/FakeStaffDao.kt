package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.dao.StaffDao
import com.eastwest.hospicecare.data.entity.CareTeamMember
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.data.entity.StaffSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * In-memory StaffDao for JVM unit tests (no emulator, no SQLite).
 * It copies the real table's rules that AuthService relies on: case-insensitive
 * usernames (NOCASE) and insert failing on a duplicate (OnConflictStrategy.ABORT).
 */
class FakeStaffDao : StaffDao {
    val rows = linkedMapOf<String, Staff>()

    // Bumped on every change, so observeSummaries() emits a fresh list like Room's Flow.
    private val version = MutableStateFlow(0)

    override suspend fun insert(staff: Staff) {
        check(staff.id !in rows && findByUsername(staff.username) == null) { "UNIQUE constraint failed" }
        rows[staff.id] = staff
        version.value++
    }

    override suspend fun update(staff: Staff) {
        if (staff.id in rows) rows[staff.id] = staff
        version.value++
    }

    override suspend fun findByEmail(email: String): Staff? =
        rows.values.firstOrNull { it.email.equals(email, ignoreCase = true) }

    override fun observeSummaries(): Flow<List<StaffSummary>> = version.map {
        rows.values.sortedBy { it.displayName }.map { StaffSummary(it.id, it.username, it.displayName, it.role, it.status) }
    }

    override suspend fun findById(id: String): Staff? = rows[id]

    override suspend fun findByUsername(username: String): Staff? =
        rows.values.firstOrNull { it.username.equals(username, ignoreCase = true) }

    override suspend fun count(): Int = rows.size

    override suspend fun findAssignable(): List<CareTeamMember> =
        rows.values
            .filter { it.status == StaffStatus.ACTIVE && it.role in setOf(Role.CLINICIAN, Role.NURSE, Role.HCA) }
            .sortedBy { it.displayName }
            .map { CareTeamMember(it.id, it.displayName, it.role) }
}

/** A Clock the test can move forward, for testing the 15-minute lock without waiting. */
class MutableClock(var now: Instant = Instant.parse("2026-12-02T09:00:00Z")) : Clock() {
    override fun instant(): Instant = now
    override fun millis(): Long = now.toEpochMilli()
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this

    fun advanceMinutes(minutes: Long) {
        now = now.plusSeconds(minutes * 60)
    }
}
