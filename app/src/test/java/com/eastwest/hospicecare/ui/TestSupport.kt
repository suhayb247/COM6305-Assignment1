package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.dao.CareTeamDao
import com.eastwest.hospicecare.data.dao.NextOfKinDao
import com.eastwest.hospicecare.data.dao.PatientDao
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.CareTeamMember
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.domain.FakeStaffDao
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.time.Clock
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * ViewModels launch work on Dispatchers.Main, which only exists on a real device.
 * This JUnit rule swaps in a test dispatcher before each test and restores it
 * after. "Unconfined" runs launched work immediately, so a test can call
 * vm.save() and check the result on the next line.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** In-memory next_of_kin table. */
class FakeNextOfKinDao : NextOfKinDao {
    val rows = linkedMapOf<String, NextOfKin>()

    override suspend fun insert(nextOfKin: NextOfKin) {
        check(nextOfKin.id !in rows) { "UNIQUE constraint failed" }
        rows[nextOfKin.id] = nextOfKin
    }

    override suspend fun update(nextOfKin: NextOfKin) {
        if (nextOfKin.id in rows) rows[nextOfKin.id] = nextOfKin
    }

    override suspend fun findForPatient(patientId: String) =
        rows.values.filter { it.patientId == patientId }.sortedBy { it.name }
}

/**
 * In-memory patient table. Copies the real table's rules: unique hospice and NHS
 * numbers, a live Flow for observeByStatus, and no delete function at all.
 */
class FakePatientDao(
    private val kin: FakeNextOfKinDao,
    private val careTeam: FakeCareTeamDao = FakeCareTeamDao(FakeStaffDao()),
) : PatientDao {
    private val table = MutableStateFlow<Map<String, Patient>>(emptyMap())
    val rows: Map<String, Patient> get() = table.value

    override suspend fun insert(patient: Patient) {
        check(rows.values.none {
            it.id == patient.id || it.hospiceNumber == patient.hospiceNumber ||
                it.nhsFormatNumber == patient.nhsFormatNumber
        }) { "UNIQUE constraint failed" }
        table.update { it + (patient.id to patient) }
    }

    override suspend fun update(patient: Patient) {
        if (patient.id in rows) table.update { it + (patient.id to patient) }
    }

    override suspend fun findById(id: String) = rows[id]

    override fun observeByStatus(status: PatientStatus): Flow<List<Patient>> =
        table.map { all -> all.values.filter { it.status == status }.sortedWith(compareBy({ it.lastName }, { it.firstName })) }

    // Same as the real JOIN: active patients with a care_team row for this staff member.
    override fun observeActiveForStaff(staffId: String): Flow<List<Patient>> =
        combine(table, careTeam.table) { all, team ->
            val mine = team.filter { it.staffId == staffId }.map { it.patientId }.toSet()
            all.values.filter { it.status == PatientStatus.ACTIVE && it.id in mine }
                .sortedWith(compareBy({ it.lastName }, { it.firstName }))
        }

    override suspend fun existsByNhsFormatNumber(nhsFormatNumber: String) =
        rows.values.any { it.nhsFormatNumber == nhsFormatNumber }

    override suspend fun existsByHospiceNumber(hospiceNumber: String) =
        rows.values.any { it.hospiceNumber == hospiceNumber }

    override suspend fun findByNhsFormatNumber(nhsFormatNumber: String) =
        rows.values.firstOrNull { it.nhsFormatNumber == nhsFormatNumber }

    override suspend fun insertWithNextOfKin(patient: Patient, nextOfKin: NextOfKin) {
        insert(patient)
        kin.insert(nextOfKin)
    }

    override suspend fun updateWithNextOfKin(patient: Patient, nextOfKin: NextOfKin) {
        update(patient)
        kin.update(nextOfKin)
    }
}

/** In-memory care_team table: a set of (patientId, staffId) pairs, like the composite key. */
class FakeCareTeamDao(private val staff: FakeStaffDao) : CareTeamDao {
    val table = MutableStateFlow<Set<CareTeam>>(emptySet())

    override suspend fun insert(member: CareTeam) = table.update { it + member }

    override suspend fun remove(patientId: String, staffId: String) =
        table.update { it - CareTeam(patientId, staffId) }

    override suspend fun isMember(patientId: String, staffId: String) = CareTeam(patientId, staffId) in table.value

    override fun observeMembers(patientId: String): Flow<List<CareTeamMember>> = table.map { rows ->
        rows.filter { it.patientId == patientId }
            .mapNotNull { staff.rows[it.staffId] }
            .map { CareTeamMember(it.id, it.displayName, it.role) }
            .sortedBy { it.displayName }
    }
}

/** A synthetic staff account. The hash and salt are placeholders; these tests never log in. */
fun testStaff(id: String, role: Role, status: StaffStatus = StaffStatus.ACTIVE) = Staff(
    id = id, username = id, email = "$id@example.test", displayName = "Test $id", role = role,
    status = status, passwordHash = "x", salt = "x", createdAt = 0, updatedAt = 0,
)

/**
 * Everything PatientRepository needs, wired the same way AppContainer does, with
 * fakes instead of Room. Tests call [loginAs] to choose who is making the call.
 */
class PatientTestEnv(val clock: Clock = MutableClock()) {
    val staffDao = FakeStaffDao()
    val careTeamDao = FakeCareTeamDao(staffDao)
    val kinDao = FakeNextOfKinDao()
    val patientDao = FakePatientDao(kinDao, careTeamDao)
    val sessionManager = SessionManager()
    val policy = PolicyCheck(isOnCareTeam = { p, s -> careTeamDao.isMember(p, s) })
    val repository = PatientRepository(
        patientDao, kinDao, careTeamDao, staffDao, policy, sessionManager, clock,
    )

    /** Adds the account (if new) and makes it the logged-in user. */
    fun loginAs(role: Role, id: String = role.name.lowercase()): Staff {
        val staff = staffDao.rows.getOrPut(id) { testStaff(id, role) }
        sessionManager.start(staff)
        return staff
    }
}
