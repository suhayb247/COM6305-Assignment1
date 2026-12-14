package com.eastwest.hospicecare.audit

import com.eastwest.hospicecare.data.AppointmentDraft
import com.eastwest.hospicecare.data.AppointmentTestFixture
import com.eastwest.hospicecare.data.BookingResult
import com.eastwest.hospicecare.data.CareRecordResult
import com.eastwest.hospicecare.data.CreateStaffResult
import com.eastwest.hospicecare.data.NextOfKinDetails
import com.eastwest.hospicecare.data.PatientDetails
import com.eastwest.hospicecare.data.SaveResult
import com.eastwest.hospicecare.data.StaffRepository
import com.eastwest.hospicecare.data.assertDenied
import com.eastwest.hospicecare.data.entity.AppointmentType
import com.eastwest.hospicecare.data.entity.AuditEntityType
import com.eastwest.hospicecare.data.entity.AuditLog
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.CarePlanInput
import com.eastwest.hospicecare.domain.ObservationInput
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.domain.PlaceOfCare
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.security.IntegrityIssue
import com.eastwest.hospicecare.security.IntegrityMonitor
import com.eastwest.hospicecare.security.PasswordHasher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/**
 * SR-18 / US-18: "no clinical text" in the audit trail, and no personal data
 * either: names, phone numbers, addresses, NHS numbers, usernames, emails,
 * passwords, locations and visit notes must never reach it.
 *
 * The test runs every audited action with distinctive synthetic values, then
 * checks every column of every row two ways:
 *  1. Deny-list: none of the sensitive values appears anywhere (also without spaces).
 *  2. Allow-list: the action is a known code, and every ID in the row is the ID of
 *     a real record. So even sensitive data the deny-list did not think of
 *     cannot hide in the log.
 */
class AuditPrivacyTest {

    private val f = AppointmentTestFixture()
    private val env get() = f.env
    private val hasher = PasswordHasher(iterations = 1_000)
    private val staffRepo by lazy {
        StaffRepository(env.staffDao, hasher, PasswordPolicy(), env.policy, env.sessionManager, env.clock, env.audit)
    }
    private val auth by lazy { AuthService(env.staffDao, hasher, PasswordPolicy(), env.clock, env.audit) }

    // Distinctive synthetic values, so a match can only mean a leak.
    private val firstName = "Zephyrine"
    private val lastName = "Quillfeather"
    private val nhs = "999 000 0034"
    private val phone = "07700 900321"
    private val address = "17 Quillfeather Lane"
    private val kinName = "Yarrow Quillfeather"
    private val kinPhone = "07700 900654"
    private val username = "z.quillfeather"
    private val email = "zq@example.org"
    private val staffName = "Zed Quillfeather"
    private val password = "violet harbour lantern 42"
    private val wrongPassword = "marmalade sunrise 77"
    private val location = "Room 4, Larkspur Ward"
    private val outcome = "Breathless overnight; morphine dose reviewed"
    private val breathing = "Cheyne-Stokes pattern noted"
    private val nutrition = "Taking sips of Fortisip only"
    private val symptom = "Terminal agitation increasing"
    private val note = "Daughter Yarrow asked about syringe driver"
    private val amendedNote = "Daughter asked about syringe driver; Levomepromazine discussed"
    private val goals = "Remain at home with Oramorph for breakthrough pain"
    private val wishes = "Wishes to hear Vaughan Williams; DNACPR in place"

    private val sensitive get() = listOf(
        firstName, lastName, nhs, phone, address, kinName, kinPhone, username, email, staffName,
        password, wrongPassword, location, outcome, "Morphine", "Breathless",
        breathing, nutrition, symptom, note, amendedNote, goals, wishes,
        "Cheyne", "Fortisip", "agitation", "syringe", "Levomepromazine", "Oramorph", "Vaughan", "DNACPR",
        "Pain score", "Preferred place", "End-of-life",
    )

    @Before
    fun setUp() = runTest { f.setUp() }

    @Test
    fun auditRows_containOnlyIdsAndCodes() = runTest {
        // Staff: create, failed and successful logins, disable and enable (lockout comes later).
        env.loginAs(Role.ADMIN)
        val staffId = (staffRepo.create(username, email, staffName, Role.NURSE, password.toCharArray())
            as CreateStaffResult.Created).staffId
        auth.login(username, wrongPassword.toCharArray())
        auth.login(password, password.toCharArray()) // password typed into the username box
        auth.login(username, password.toCharArray())
        env.loginAs(Role.ADMIN)
        staffRepo.setDisabled(staffId, true)
        staffRepo.setDisabled(staffId, false)

        // Patient: create, update, care team, archive.
        env.loginAs(Role.RECEPTIONIST)
        val details = PatientDetails(firstName, lastName, nhs, LocalDate.of(1944, 4, 4), phone, address,
            LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 25))
        val patientId = (env.repository.register(details, NextOfKinDetails(kinName, "Daughter", kinPhone))
            as SaveResult.Saved).patientId
        env.repository.update(patientId, details.copy(phone = kinPhone), NextOfKinDetails(kinName, "Son", phone))
        env.loginAs(Role.ADMIN)
        env.repository.addToCareTeam(patientId, "hca-1")
        env.repository.addToCareTeam(patientId, staffId)
        env.repository.removeFromCareTeam(patientId, staffId)
        repeat(5) { auth.login(username, wrongPassword.toCharArray()) } // lockout (now off the team)

        // Appointments and a visit with clinical outcome notes.
        env.loginAs(Role.RECEPTIONIST)
        val draft = AppointmentDraft(patientId, "hca-1", f.at(10), f.at(11), AppointmentType.HOME_VISIT, location)
        val appointmentId = (f.appointments.book(draft) as BookingResult.Saved).appointmentId
        f.appointments.reschedule(appointmentId, draft.copy(start = f.at(12), end = f.at(13)))
        val toCancel = (f.appointments.book(draft) as BookingResult.Saved).appointmentId
        f.appointments.cancel(toCancel)
        env.loginAs(Role.HCA, "hca-1")
        f.visits.checkIn(appointmentId)
        f.clock.advanceMinutes(30)
        f.visits.checkOut(appointmentId, outcome)

        // Care records (US-14 to US-16): every type, an amendment and two plan versions.
        env.careTeamDao.insert(CareTeam(patientId, "nurse-1"))
        env.careTeamDao.insert(CareTeam(patientId, "clinician-1"))
        env.loginAs(Role.HCA, "hca-1")
        env.careRecords.addObservation(patientId, ObservationInput(7, breathing, nutrition, outcome))
        env.loginAs(Role.NURSE, "nurse-1")
        env.careRecords.addEntry(patientId, CareRecordType.SYMPTOM, symptom)
        val noteId = (env.careRecords.addEntry(patientId, CareRecordType.NOTE, note) as CareRecordResult.Saved).recordId
        env.careRecords.amendEntry(noteId, amendedNote)
        env.loginAs(Role.CLINICIAN, "clinician-1")
        val plan = CarePlanInput(goals, PlaceOfCare.HOME, wishes)
        val planId = (env.careRecords.saveCarePlan(patientId, plan, null) as CareRecordResult.Saved).recordId
        env.careRecords.saveCarePlan(patientId, plan.copy(goals = "$goals; $symptom"), planId)

        // Denials, logout and archive.
        env.loginAs(Role.RECEPTIONIST)
        assertDenied { env.careRecords.history(noteId) }
        env.loginAs(Role.ADMIN)
        assertDenied { env.careRecords.getCarePlan(patientId) }
        env.loginAs(Role.RECEPTIONIST)
        assertDenied { f.visits.checkOut(appointmentId, outcome) }
        env.loginAs(Role.NURSE, "nurse-2")
        assertDenied { env.repository.getPatient(patientId) }
        env.loginAs(Role.RECEPTIONIST)
        env.repository.archive(patientId, PatientStatus.DECEASED)
        env.sessionManager.logout()

        // SR-16: an app start on a device that fails every integrity check.
        IntegrityMonitor(check = { IntegrityIssue.entries.toSet() }, audit = { env.audit }).runOnce()

        val rows = env.auditDao.rows
        assertCoversEveryAction(rows)
        assertEquals("care records written", 6, env.careRecordDao.rows.size)
        rows.forEach { assertNoSensitiveText(it); assertOnlyKnownCodesAndIds(it) }
    }

    /** The scenario above really did exercise every action, so the scan is meaningful. */
    private fun assertCoversEveryAction(rows: List<AuditLog>) {
        val seen = rows.map { it.action }.toSet()
        val missing = AuditAction.entries.map { it.name }.filter { it !in seen } - AuditAction.SESSION_TIMEOUT.name
        assertEquals("actions not exercised", emptyList<String>(), missing) // timeout: SessionTimeoutTest
        assertTrue(seen.any { it in Permission.entries.map { p -> p.name } })
    }

    private fun AuditLog.columns() = listOf(timestamp.toString(), actorId, action, entityType?.name, entityId, outcome.name)

    private fun assertNoSensitiveText(row: AuditLog) {
        val text = row.columns().filterNotNull().joinToString(" | ")
        sensitive.forEach { value ->
            listOf(value, value.replace(" ", "")).forEach {
                if (text.contains(it, ignoreCase = true)) fail("audit row contains \"$it\": $text")
            }
        }
    }

    private fun assertOnlyKnownCodesAndIds(row: AuditLog) {
        val codes = AuditAction.entries.map { it.name } + Permission.entries.map { it.name }
        assertTrue("unknown action ${row.action}", row.action in codes)

        val ids = env.staffDao.rows.keys + env.patientDao.rows.keys + env.appointmentDao.rows.keys +
            env.visitDao.rows.keys + env.careRecordDao.rows.map { it.id }
        row.actorId?.let { assertTrue("actor is not a staff ID: $it", it in env.staffDao.rows.keys) }
        if (row.entityType == AuditEntityType.DEVICE) {
            // INTEGRITY_WARNING: the entity is a list of failed-check codes, e.g. "ROOTED,EMULATOR".
            val issueCodes = IntegrityIssue.entries.map { it.name }
            assertTrue("not integrity codes: ${row.entityId}", row.entityId!!.split(",").all { it in issueCodes })
            return
        }
        row.entityId?.let { id ->
            val parts = id.split("/") // a care-team link is "patientId/staffId"
            assertTrue("entity is not a record ID: $id", parts.size in 1..2 && parts.all { it in ids })
        }
    }
}
