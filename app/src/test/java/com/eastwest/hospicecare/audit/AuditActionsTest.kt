package com.eastwest.hospicecare.audit

import com.eastwest.hospicecare.data.AppointmentTestFixture
import com.eastwest.hospicecare.data.BookingResult
import com.eastwest.hospicecare.data.CareRecordResult
import com.eastwest.hospicecare.data.CreateStaffResult
import com.eastwest.hospicecare.data.NextOfKinDetails
import com.eastwest.hospicecare.data.PatientDetails
import com.eastwest.hospicecare.data.SaveResult
import com.eastwest.hospicecare.data.StaffRepository
import com.eastwest.hospicecare.data.StatusChangeResult
import com.eastwest.hospicecare.data.VisitResult
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.AuditLog
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.CarePlanInput
import com.eastwest.hospicecare.domain.ObservationInput
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.security.PasswordHasher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/**
 * US-18: each data-changing action writes EXACTLY ONE audit row, with the
 * right action, actor, entity and outcome. Rejected attempts that change nothing
 * (validation, clashes) write none. Synthetic data only.
 */
class AuditActionsTest {

    private val f = AppointmentTestFixture()
    private val env get() = f.env
    private val staffRepo by lazy {
        StaffRepository(
            env.staffDao, PasswordHasher(iterations = 1_000), PasswordPolicy(), env.policy, env.sessionManager,
            env.clock, env.audit,
        )
    }

    @Before
    fun setUp() = runTest { f.setUp() }

    /** Runs [block] and returns the single row it wrote; fails if it wrote 0 or 2+. */
    private suspend fun onlyRowFrom(block: suspend () -> Unit): AuditLog {
        val before = env.auditDao.rows.size
        block()
        val written = env.auditDao.rows.drop(before)
        assertEquals("rows written: ${written.map { it.action }}", 1, written.size)
        return written.single()
    }

    private fun AuditLog.assertIs(action: AuditAction, actor: String, type: AuditEntityType, id: String) {
        assertEquals(action.name, this.action)
        assertEquals(actor, actorId)
        assertEquals(type, entityType)
        assertEquals(id, entityId)
        assertEquals(AuditOutcome.SUCCESS, outcome)
    }

    private val details = PatientDetails(
        "Cara", "Synthetic", "9990000034", LocalDate.of(1950, 5, 5), "07700 900789", "2 Test Road",
        LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 25),
    )
    private val kin = NextOfKinDetails("Dee Synthetic", "Son", "07700 900111")

    // ---- Staff (US-08, US-09) ---------------------------------------------------------

    @Test
    fun staffCreate_disable_enable() = runTest {
        env.loginAs(Role.ADMIN)
        var newId = ""
        onlyRowFrom {
            newId = (staffRepo.create("c.synthetic", "c@example.org", "Cal Synthetic", Role.NURSE,
                "violet harbour lantern 42".toCharArray()) as CreateStaffResult.Created).staffId
        }.assertIs(AuditAction.STAFF_CREATE, "admin", AuditEntityType.STAFF, newId)

        onlyRowFrom { assertEquals(StatusChangeResult.Done, staffRepo.setDisabled(newId, true)) }
            .assertIs(AuditAction.STAFF_DISABLE, "admin", AuditEntityType.STAFF, newId)
        onlyRowFrom { assertEquals(StatusChangeResult.Done, staffRepo.setDisabled(newId, false)) }
            .assertIs(AuditAction.STAFF_ENABLE, "admin", AuditEntityType.STAFF, newId)
    }

    @Test
    fun staffCreate_rejected_writesNothing() = runTest {
        env.loginAs(Role.ADMIN)
        val before = env.auditDao.rows.size
        staffRepo.create("c.synthetic", "not-an-email", "Cal Synthetic", Role.NURSE, "short".toCharArray())
        assertEquals(before, env.auditDao.rows.size)
    }

    // ---- Patients and care team (US-03, US-04, US-05) --------------------------------------

    @Test
    fun patientCreate_update_archive() = runTest {
        env.loginAs(Role.RECEPTIONIST)
        var id = ""
        onlyRowFrom { id = (env.repository.register(details, kin) as SaveResult.Saved).patientId }
            .assertIs(AuditAction.PATIENT_CREATE, "receptionist", AuditEntityType.PATIENT, id)
        onlyRowFrom { env.repository.update(id, details.copy(phone = "07700 900999"), kin) }
            .assertIs(AuditAction.PATIENT_UPDATE, "receptionist", AuditEntityType.PATIENT, id)
        onlyRowFrom { env.repository.archive(id, PatientStatus.DISCHARGED) }
            .assertIs(AuditAction.PATIENT_ARCHIVE, "receptionist", AuditEntityType.PATIENT, id)
    }

    @Test
    fun careTeamAdd_remove() = runTest {
        env.loginAs(Role.ADMIN)
        val link = AuditLogger.careTeamId(f.onTeam, "nurse-2")
        onlyRowFrom { env.repository.addToCareTeam(f.onTeam, "nurse-2") }
            .assertIs(AuditAction.CARE_TEAM_ADD, "admin", AuditEntityType.CARE_TEAM, link)
        onlyRowFrom { env.repository.removeFromCareTeam(f.onTeam, "nurse-2") }
            .assertIs(AuditAction.CARE_TEAM_REMOVE, "admin", AuditEntityType.CARE_TEAM, link)
    }

    // ---- Appointments and visits (US-11, US-13) ---------------------------------------------

    @Test
    fun appointmentBook_reschedule_cancel() = runTest {
        env.loginAs(Role.RECEPTIONIST)
        var id = ""
        onlyRowFrom { id = (f.appointments.book(f.draft(f.onTeam, "nurse-1", 10, 11)) as BookingResult.Saved).appointmentId }
            .assertIs(AuditAction.APPOINTMENT_BOOK, "receptionist", AuditEntityType.APPOINTMENT, id)
        onlyRowFrom { f.appointments.reschedule(id, f.draft(f.onTeam, "nurse-1", 12, 13)) }
            .assertIs(AuditAction.APPOINTMENT_RESCHEDULE, "receptionist", AuditEntityType.APPOINTMENT, id)
        onlyRowFrom { f.appointments.cancel(id) }
            .assertIs(AuditAction.APPOINTMENT_CANCEL, "receptionist", AuditEntityType.APPOINTMENT, id)
    }

    @Test
    fun rejectedBookings_writeNothing() = runTest {
        f.bookAsReceptionist(f.onTeam, "nurse-1", 10, 11)
        val before = env.auditDao.rows.size
        assertTrue(f.appointments.book(f.draft(f.onTeam, "nurse-1", 10, 11)) is BookingResult.Conflict)
        assertTrue(f.appointments.book(f.draft(f.onTeam, "nurse-2", 12, 13)) is BookingResult.Invalid)
        assertEquals(before, env.auditDao.rows.size)
    }

    @Test
    fun visitCheckIn_checkOut() = runTest {
        val appointmentId = f.bookAsReceptionist(f.onTeam, "hca-1")
        env.loginAs(Role.HCA, "hca-1")
        onlyRowFrom { assertEquals(VisitResult.Done, f.visits.checkIn(appointmentId)) }
        val visitId = env.visitDao.rows.values.single().id
        env.auditDao.rows.last().assertIs(AuditAction.VISIT_CHECK_IN, "hca-1", AuditEntityType.VISIT, visitId)

        f.clock.advanceMinutes(30)
        onlyRowFrom { assertEquals(VisitResult.Done, f.visits.checkOut(appointmentId, "Comfortable, settled.")) }
            .assertIs(AuditAction.VISIT_CHECK_OUT, "hca-1", AuditEntityType.VISIT, visitId)
    }

    // ---- Care records (US-14, US-15, US-16) -----------------------------------------------

    private fun CareRecordResult.id() = (this as CareRecordResult.Saved).recordId

    @Test
    fun careRecordCreate_amend_carePlanUpdate_withTheNewVersionsId() = runTest {
        val records = env.careRecords
        env.loginAs(Role.HCA, "hca-1")
        var obs = ""
        onlyRowFrom { obs = records.addObservation(f.onTeam, ObservationInput(4, breathing = "Settled")).id() }
            .assertIs(AuditAction.CARE_RECORD_CREATE, "hca-1", AuditEntityType.CARE_RECORD, obs)

        env.loginAs(Role.NURSE, "nurse-1")
        var note = ""
        onlyRowFrom { note = records.addEntry(f.onTeam, CareRecordType.NOTE, "Synthetic note").id() }
            .assertIs(AuditAction.CARE_RECORD_CREATE, "nurse-1", AuditEntityType.CARE_RECORD, note)
        var v2 = ""
        onlyRowFrom { v2 = records.amendEntry(note, "Synthetic note, amended").id() }
            .assertIs(AuditAction.CARE_RECORD_AMEND, "nurse-1", AuditEntityType.CARE_RECORD, v2)

        env.loginAs(Role.CLINICIAN, "clinician-1")
        env.careTeamDao.insert(CareTeam(f.onTeam, "clinician-1")) // put straight on the team
        var plan1 = ""
        onlyRowFrom { plan1 = records.saveCarePlan(f.onTeam, CarePlanInput("Comfort"), null).id() }
            .assertIs(AuditAction.CARE_PLAN_UPDATE, "clinician-1", AuditEntityType.CARE_RECORD, plan1)
        var plan2 = ""
        onlyRowFrom { plan2 = records.saveCarePlan(f.onTeam, CarePlanInput("Comfort at home"), plan1).id() }
            .assertIs(AuditAction.CARE_PLAN_UPDATE, "clinician-1", AuditEntityType.CARE_RECORD, plan2)
    }

    @Test
    fun rejectedCareRecords_writeNothing() = runTest {
        env.loginAs(Role.NURSE, "nurse-1")
        val before = env.auditDao.rows.size
        assertTrue(env.careRecords.addEntry(f.onTeam, CareRecordType.NOTE, "") is CareRecordResult.Rejected)
        assertTrue(env.careRecords.addObservation(f.onTeam, ObservationInput(11)) is CareRecordResult.Rejected)
        assertEquals(before, env.auditDao.rows.size)
    }
}
