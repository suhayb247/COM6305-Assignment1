package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.audit.AuditLogger
import com.eastwest.hospicecare.audit.FakeAuditLogDao
import com.eastwest.hospicecare.data.AppointmentRepository
import com.eastwest.hospicecare.data.CareRecordRepository
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.VisitRepository
import com.eastwest.hospicecare.data.dao.AppointmentDao
import com.eastwest.hospicecare.data.dao.CareRecordDao
import com.eastwest.hospicecare.data.dao.CareTeamDao
import com.eastwest.hospicecare.data.dao.NextOfKinDao
import com.eastwest.hospicecare.data.dao.PatientDao
import com.eastwest.hospicecare.data.dao.VisitDao
import com.eastwest.hospicecare.data.entity.Appointment
import com.eastwest.hospicecare.data.entity.AppointmentRow
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.CareRecord
import com.eastwest.hospicecare.data.entity.CareRecordRow
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.CareTeamMember
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.data.entity.Visit
import com.eastwest.hospicecare.domain.FakeStaffDao
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.testSessionManager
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

/**
 * In-memory appointment table. findClashes is written out here as plain filters
 * (the same conditions as the SQL), independently of ConflictChecker, so the
 * repository tests do not just test the rule against itself.
 */
class FakeAppointmentDao(
    private val patients: FakePatientDao,
    private val staff: FakeStaffDao,
    private val careTeam: FakeCareTeamDao,
) : AppointmentDao {
    val table = MutableStateFlow<Map<String, Appointment>>(emptyMap())
    val rows: Map<String, Appointment> get() = table.value

    override suspend fun insert(appointment: Appointment) {
        check(appointment.id !in rows) { "UNIQUE constraint failed" }
        table.update { it + (appointment.id to appointment) }
    }

    override suspend fun update(appointment: Appointment) {
        if (appointment.id in rows) table.update { it + (appointment.id to appointment) }
    }

    override suspend fun findById(id: String) = rows[id]

    private fun Appointment.toRow(): AppointmentRow {
        val p = patients.rows.getValue(patientId)
        return AppointmentRow(id, patientId, p.firstName, p.lastName, staffId,
            staff.rows.getValue(staffId).displayName, startTime, endTime, type, location, status)
    }

    override suspend fun findClashes(staffId: String, patientId: String, start: Long, end: Long, excludeId: String?) =
        rows.values.filter {
            it.status != AppointmentStatus.CANCELLED && it.id != excludeId &&
                (it.staffId == staffId || it.patientId == patientId) &&
                it.startTime < end && it.endTime > start
        }.sortedBy { it.startTime }.map { it.toRow() }

    override suspend fun findRow(id: String) = rows[id]?.toRow()

    private fun observe(from: Long, to: Long, patientId: String?, keep: (Appointment) -> Boolean) =
        combine(table, careTeam.table) { all, _ ->
            all.values.filter { it.startTime >= from && it.startTime < to && (patientId == null || it.patientId == patientId) }
                .filter(keep).sortedBy { it.startTime }.map { it.toRow() }
        }

    override fun observeAll(from: Long, to: Long, patientId: String?) = observe(from, to, patientId) { true }

    override fun observeForCareTeam(staffId: String, from: Long, to: Long, patientId: String?) =
        observe(from, to, patientId) { CareTeam(it.patientId, staffId) in careTeam.table.value }

    override fun observeOwn(staffId: String, from: Long, to: Long, patientId: String?) =
        observe(from, to, patientId) { it.staffId == staffId }
}

/** In-memory visit table, with the unique appointmentId rule. */
class FakeVisitDao(private val appointments: FakeAppointmentDao) : VisitDao {
    val rows = linkedMapOf<String, Visit>()

    override suspend fun insert(visit: Visit) {
        check(visit.id !in rows && rows.values.none { it.appointmentId == visit.appointmentId }) { "UNIQUE constraint failed" }
        rows[visit.id] = visit
    }

    override suspend fun findForAppointment(appointmentId: String) = rows.values.firstOrNull { it.appointmentId == appointmentId }

    override suspend fun checkOut(visit: Visit, appointment: Appointment) {
        rows[visit.id] = visit
        appointments.update(appointment)
    }
}

/**
 * In-memory care_record table. Like the real one it has no update or delete;
 * insert enforces the unique id, the unique supersedesId (a version is replaced
 * only once) and the foreign key on supersedesId. insertAmendment is NOT
 * overridden: the DAO interface's own default method runs, so the tests cover it.
 */
class FakeCareRecordDao(private val staff: FakeStaffDao) : CareRecordDao {
    val table = MutableStateFlow<List<CareRecord>>(emptyList())
    val rows: List<CareRecord> get() = table.value

    override suspend fun insert(record: CareRecord) {
        check(rows.none { it.id == record.id }) { "UNIQUE constraint failed: id" }
        record.supersedesId?.let { previous ->
            check(rows.any { it.id == previous }) { "FOREIGN KEY constraint failed" }
            check(rows.none { it.supersedesId == previous }) { "UNIQUE constraint failed: supersedesId" }
        }
        table.update { it + record }
    }

    override suspend fun findById(id: String) = rows.firstOrNull { it.id == id }

    override suspend fun findSuccessorId(id: String) = rows.firstOrNull { it.supersedesId == id }?.id

    private fun CareRecord.toRow(): CareRecordRow {
        val author = staff.rows.getValue(authorId)
        return CareRecordRow(id, patientId, authorId, author.displayName, author.role, type, content, painScore,
            version, supersedesId, createdAt)
    }

    override suspend fun findRow(id: String) = findById(id)?.toRow()

    private fun List<CareRecord>.latest() = filter { r -> none { it.supersedesId == r.id } }

    override fun observeTimeline(patientId: String, type: CareRecordType?): Flow<List<CareRecordRow>> = table.map { all ->
        all.latest()
            .filter { it.patientId == patientId && it.type != CareRecordType.CARE_PLAN && (type == null || it.type == type) }
            .sortedWith(compareByDescending<CareRecord> { it.createdAt }.thenByDescending { it.version })
            .map { it.toRow() }
    }

    override suspend fun findCurrentCarePlan(patientId: String) =
        rows.latest().firstOrNull { it.patientId == patientId && it.type == CareRecordType.CARE_PLAN }?.toRow()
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
    val auditDao = FakeAuditLogDao(staffNames = { staffDao.rows[it]?.displayName })
    val audit = AuditLogger(auditDao, clock)
    val sessionManager = testSessionManager(audit)
    val policy = PolicyCheck(
        isOnCareTeam = { p, s -> careTeamDao.isMember(p, s) },
        onDenied = { actor, permission, patient -> audit.denied(actor, permission, patient) },
    )
    val repository = PatientRepository(
        patientDao, kinDao, careTeamDao, staffDao, policy, sessionManager, clock, audit,
    )
    val appointmentDao = FakeAppointmentDao(patientDao, staffDao, careTeamDao)
    val visitDao = FakeVisitDao(appointmentDao)
    val appointments = AppointmentRepository(
        appointmentDao, visitDao, patientDao, staffDao, careTeamDao, policy, sessionManager, clock, audit,
    )
    val visits = VisitRepository(visitDao, appointmentDao, policy, sessionManager, clock, audit)
    val careRecordDao = FakeCareRecordDao(staffDao)
    val careRecords = CareRecordRepository(careRecordDao, policy, sessionManager, clock, audit)

    /** Adds the account (if new) and makes it the logged-in user. */
    fun loginAs(role: Role, id: String = role.name.lowercase()): Staff {
        val staff = staffDao.rows.getOrPut(id) { testStaff(id, role) }
        sessionManager.start(staff)
        return staff
    }
}
