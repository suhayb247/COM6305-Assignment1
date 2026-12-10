package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.Role
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

/**
 * Every Role x Permission pair (5 x 20 = 100 cases) checked against the RBAC
 * matrix (04-rbac-matrix.md, US-10).
 *
 * The expected values are typed out again here as a grid, read straight from the
 * matrix document, instead of being copied from PolicyCheck.GRANTS. If someone
 * edits GRANTS by mistake, the two disagree and a test fails.
 *
 * Codes: A = all patients, T = care team only, O = own only, - = no access.
 */
@RunWith(Parameterized::class)
class PolicyCheckMatrixTest(
    private val role: Role,
    private val permission: Permission,
    private val expected: Scope?,
) {

    companion object {
        //                         ADMIN CLIN NURSE HCA RECEP
        private val GRID = """
            PATIENT_CREATE          -    -    -    -    A
            PATIENT_READ            A    T    T    T    A
            PATIENT_UPDATE          -    T    T    -    A
            PATIENT_ARCHIVE         -    -    -    -    A
            NEXT_OF_KIN_UPDATE      -    -    -    -    A
            CARE_TEAM_READ          A    T    T    T    A
            CARE_TEAM_MANAGE        A    T    -    -    -
            STAFF_MANAGE            A    -    -    -    -
            APPOINTMENT_READ        A    T    T    O    A
            APPOINTMENT_MANAGE      -    T    T    -    A
            APPOINTMENT_CANCEL      -    -    -    -    A
            VISIT_READ              -    T    T    O    -
            VISIT_TIME_READ         A    -    -    -    A
            VISIT_RECORD            -    T    T    O    -
            OBSERVATION_CREATE      -    T    T    T    -
            CARE_NOTE_WRITE         -    T    T    -    -
            CARE_RECORD_READ        -    T    T    T    -
            CARE_PLAN_WRITE         -    T    -    -    -
            CARE_PLAN_READ          -    T    T    T    -
            AUDIT_READ              A    -    -    -    -
        """.trimIndent()

        private val ROLE_COLUMNS = listOf(Role.ADMIN, Role.CLINICIAN, Role.NURSE, Role.HCA, Role.RECEPTIONIST)

        private fun code(c: String): Scope? = when (c) {
            "A" -> Scope.ALL
            "T" -> Scope.CARE_TEAM
            "O" -> Scope.OWN
            "-" -> null
            else -> error("Unknown code $c")
        }

        @JvmStatic
        @Parameterized.Parameters(name = "{0} {1} -> {2}")
        fun cases(): List<Array<Any?>> {
            val rows = GRID.lines().map { it.trim().split(Regex("\\s+")) }
            // Guard: the grid must list every permission exactly once, so no
            // permission can be added to the enum without being tested here.
            assertEquals(Permission.entries.map { it.name }.sorted(), rows.map { it[0] }.sorted())
            return rows.flatMap { cols ->
                val permission = Permission.valueOf(cols[0])
                ROLE_COLUMNS.mapIndexed { i, role -> arrayOf<Any?>(role, permission, code(cols[i + 1])) }
            }
        }
    }

    // Membership lookup that always says yes: this test is about the role grid only.
    private val policy = PolicyCheck(isOnCareTeam = { _, _ -> true })

    @Test
    fun scopeMatchesMatrix() {
        assertEquals(expected, policy.scopeFor(role, permission))
    }

    @Test
    fun requireAgreesWithScope() = runTest {
        val decision = policy.require(Session("staff-1", "Test User", role), permission)
        val expectedDecision = if (expected == null) "Denied" else "Allowed"
        assertEquals(expectedDecision, if (decision is Decision.Allowed) "Allowed" else "Denied")
    }
}
