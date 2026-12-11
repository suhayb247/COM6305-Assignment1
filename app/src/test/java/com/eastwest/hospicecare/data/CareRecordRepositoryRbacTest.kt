package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.CarePlanInput
import com.eastwest.hospicecare.domain.ObservationInput
import com.eastwest.hospicecare.domain.PlaceOfCare
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The care record rows of the RBAC matrix (04-rbac-matrix.md), US-10, US-14,
 * US-16 and MUC-02, tested by calling CareRecordRepository DIRECTLY, as a
 * deep link or a tampered UI would. Hiding buttons is not what is being tested.
 */
class CareRecordRepositoryRbacTest {

    private val f = CareRecordTestFixture()
    private val repo get() = f.repo
    private val plan = CarePlanInput("Keep comfortable at home", PlaceOfCare.HOME, "Synthetic wishes")

    @Before
    fun setUp() = runTest { f.setUp() }

    /** Every read and write the repository offers, against [patientId] and an existing [recordId]. */
    private fun everyCall(patientId: String, recordId: String): List<suspend () -> Unit> = listOf(
        { repo.observeTimeline(patientId).first() },
        { repo.getRecord(recordId) },
        { repo.history(recordId) },
        { repo.getCarePlan(patientId) },
        { repo.addObservation(patientId, ObservationInput(2)) },
        { repo.addEntry(patientId, CareRecordType.SYMPTOM, "Synthetic symptom") },
        { repo.addEntry(patientId, CareRecordType.NOTE, "Synthetic note") },
        { repo.amendEntry(recordId, "Synthetic amendment") },
        { repo.saveCarePlan(patientId, plan, basedOnId = null) },
    )

    // ---- Receptionist and Admin: no care-record or care-plan access at all ---------------
    // (closes the test deferred from R2: denied at the repository, not only in the UI)

    @Test
    fun receptionistAndAdmin_cannotReadOrWriteAnything_evenCallingTheRepositoryDirectly() = runTest {
        val noteId = f.noteByNurse()
        f.asClinician()
        val planId = f.saved(repo.saveCarePlan(f.onTeam, plan, basedOnId = null))

        for (role in listOf(Role.RECEPTIONIST, Role.ADMIN)) {
            f.env.loginAs(role)
            (everyCall(f.onTeam, noteId) + everyCall(f.onTeam, planId)).forEach { call -> assertDenied { call() } }
        }
        assertEquals("nothing written by them", 2, f.env.careRecordDao.rows.size)
    }

    @Test
    fun denials_areAudited() = runTest {
        f.env.loginAs(Role.RECEPTIONIST)
        val before = f.env.auditDao.rows.size
        assertDenied { repo.getCarePlan(f.onTeam) }
        val row = f.env.auditDao.rows.drop(before).single()
        assertEquals("CARE_PLAN_READ", row.action)
        assertEquals(AuditOutcome.DENIED, row.outcome)
        assertEquals(f.onTeam, row.entityId)
    }

    @Test
    fun noSession_isDenied() = runTest {
        f.env.sessionManager.logout()
        assertDenied { repo.observeTimeline(f.onTeam).first() }
        assertDenied { repo.addObservation(f.onTeam, ObservationInput(1)) }
    }

    // ---- HCA: observations only, reads on own care team -----------------------------------

    @Test
    fun hca_canAddObservation_butNotSymptomNoteOrCarePlan() = runTest {
        f.observationByHca()
        assertDenied { repo.addEntry(f.onTeam, CareRecordType.SYMPTOM, "Synthetic symptom") }
        assertDenied { repo.addEntry(f.onTeam, CareRecordType.NOTE, "Synthetic note") }
        assertDenied { repo.saveCarePlan(f.onTeam, plan, basedOnId = null) }
    }

    @Test
    fun hca_canReadRecordsAndPlan_butCannotAmendANote() = runTest {
        val noteId = f.noteByNurse()
        f.asClinician()
        repo.saveCarePlan(f.onTeam, plan, null)
        f.asHca()
        assertEquals(1, repo.observeTimeline(f.onTeam).first().size)
        assertNotNull(repo.getCarePlan(f.onTeam))
        assertDenied { repo.amendEntry(noteId, "Changed by HCA") }
    }

    // ---- Nurse: observations, symptoms, notes; reads the plan but cannot edit it -----------

    @Test
    fun nurse_canAddAllThreeAndAmendNotes() = runTest {
        f.asNurse()
        f.saved(repo.addObservation(f.onTeam, ObservationInput(5)))
        f.saved(repo.addEntry(f.onTeam, CareRecordType.SYMPTOM, "Synthetic: mild nausea"))
        val note = f.saved(repo.addEntry(f.onTeam, CareRecordType.NOTE, "Synthetic note"))
        f.saved(repo.amendEntry(note, "Synthetic note, corrected"))
        assertEquals(3, repo.observeTimeline(f.onTeam).first().size)
    }

    @Test
    fun nurse_cannotEditCarePlan_butCanRead() = runTest {
        f.asClinician()
        val v1 = f.saved(repo.saveCarePlan(f.onTeam, plan, null))
        f.asNurse()
        assertDenied { repo.saveCarePlan(f.onTeam, plan.copy(goals = "Changed by nurse"), basedOnId = v1) }
        assertDenied { repo.saveCarePlan(f.onTeam, plan, basedOnId = null) }
        assertEquals(v1, repo.getCarePlan(f.onTeam)!!.id)
        assertEquals(1, repo.history(v1).size)
    }

    @Test
    fun nurse_outsideCareTeam_isDenied() = runTest {
        val noteId = f.noteByNurse()
        f.env.loginAs(Role.NURSE, "nurse-2") // on offTeam's team only
        everyCall(f.onTeam, noteId).forEach { call -> assertDenied { call() } }
    }

    @Test
    fun nurse_removedFromTeam_losesAccess() = runTest {
        val noteId = f.noteByNurse()
        f.env.loginAs(Role.ADMIN)
        f.env.repository.removeFromCareTeam(f.onTeam, "nurse-1")
        f.asNurse()
        assertDenied { repo.history(noteId) }
        assertDenied { repo.observeTimeline(f.onTeam).first() }
    }

    @Test
    fun unknownRecordId_isDeniedLikeAForbiddenOne() = runTest {
        f.asNurse()
        assertDenied { repo.history("no-such-record") }
        assertDenied { repo.amendEntry("no-such-record", "x") }
    }

    // ---- Clinician: everything, including the care plan ----------------------------------

    @Test
    fun clinician_canCreateAndAmendCarePlan_andAllRecordTypes() = runTest {
        f.asClinician()
        val v1 = f.saved(repo.saveCarePlan(f.onTeam, plan, basedOnId = null))
        val v2 = f.saved(repo.saveCarePlan(f.onTeam, plan.copy(preferredPlaceOfCare = PlaceOfCare.HOSPICE), basedOnId = v1))
        assertEquals(v2, repo.getCarePlan(f.onTeam)!!.id)
        f.saved(repo.addObservation(f.onTeam, ObservationInput(1)))
        f.saved(repo.addEntry(f.onTeam, CareRecordType.SYMPTOM, "Synthetic symptom"))
        val note = f.saved(repo.addEntry(f.onTeam, CareRecordType.NOTE, "Synthetic note"))
        f.saved(repo.amendEntry(note, "Synthetic note v2"))
    }

    @Test
    fun clinician_offTeam_cannotEditPlan() = runTest {
        f.asClinician()
        assertDenied { repo.saveCarePlan(f.offTeam, plan, null) }
        assertTrue(f.env.careRecordDao.rows.isEmpty())
    }
}
