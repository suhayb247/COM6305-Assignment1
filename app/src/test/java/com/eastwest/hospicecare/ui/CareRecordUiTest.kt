package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.CareRecordTestFixture
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.PlaceOfCare
import com.eastwest.hospicecare.ui.carerecords.CarePlanViewModel
import com.eastwest.hospicecare.ui.carerecords.CareRecordEditorViewModel
import com.eastwest.hospicecare.ui.carerecords.CareRecordHistoryViewModel
import com.eastwest.hospicecare.ui.carerecords.CareRecordsViewModel
import com.eastwest.hospicecare.ui.patients.PatientDetailViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * US-14 to US-16 screens: each role sees only what it may use, Receptionist and
 * Admin never see the care records section, and a typed-in route shows "no
 * access" with no clinical data. The repository tests prove the real checks.
 */
class CareRecordUiTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val f = CareRecordTestFixture()
    private val env get() = f.env

    @Before
    fun setUp() = runBlocking { f.setUp() }

    private fun detailVm() = PatientDetailViewModel(env.repository, f.onTeam, env.policy, env.sessionManager).apply { load() }
    private fun timelineVm(patientId: String = f.onTeam) =
        CareRecordsViewModel(env.careRecords, patientId, env.policy, env.sessionManager, env.clock)
    private fun planVm() = CarePlanViewModel(env.careRecords, f.onTeam, env.policy, env.sessionManager, env.clock).apply { load() }
    private fun historyVm(id: String) =
        CareRecordHistoryViewModel(env.careRecords, id, env.policy, env.sessionManager, env.clock).apply { load() }

    @Test
    fun receptionistAndAdmin_neverSeeTheCareRecordsSection_andTypedRoutesShowNoAccess() = runBlocking {
        val noteId = f.noteByNurse()
        for (role in listOf(Role.RECEPTIONIST, Role.ADMIN)) {
            env.loginAs(role)
            val detail = detailVm().state.value
            assertFalse(detail.canReadCareRecords)
            assertFalse(detail.canReadCarePlan)

            val timeline = timelineVm().state.value
            assertTrue(timeline.accessDenied)
            assertTrue(timeline.records.isEmpty())
            assertTrue(planVm().state.value.accessDenied)
            assertTrue(historyVm(noteId).state.value.accessDenied)
            assertTrue(CareRecordEditorViewModel(env.careRecords, f.onTeam, null, noteId).state.value.accessDenied)
        }
    }

    @Test
    fun hca_seesSection_canAddObservationOnly() = runBlocking {
        f.asHca()
        assertTrue(detailVm().state.value.canReadCareRecords)
        val timeline = timelineVm().state.value
        assertTrue(timeline.canAddObservation)
        assertFalse(timeline.canAddNote)
        assertFalse(planVm().state.value.canEdit)
    }

    @Test
    fun nurse_canAddAndAmendNotes_butNotEditPlan() = runBlocking {
        val noteId = f.noteByNurse()
        val timeline = timelineVm().state.value
        assertTrue(timeline.canAddObservation && timeline.canAddNote)
        assertTrue(historyVm(noteId).state.value.canAmend)
        assertFalse(planVm().state.value.canEdit)
    }

    @Test
    fun timeline_filterShowsOnlyThatType() = runBlocking {
        f.noteByNurse()
        f.observationByHca()
        val vm = timelineVm()
        assertEquals(2, vm.state.value.records.size)
        vm.setFilter(CareRecordType.OBSERVATION)
        assertEquals(listOf(CareRecordType.OBSERVATION), vm.state.value.records.map { it.type })
        vm.setFilter(null)
        assertEquals(2, vm.state.value.records.size)
    }

    @Test
    fun editor_addObservationWithSlider_thenAmendNote_showsBothVersions() = runBlocking {
        f.asNurse()
        val obs = CareRecordEditorViewModel(env.careRecords, f.onTeam, CareRecordType.OBSERVATION, null)
        obs.onPainScore(7.4f) // the slider snaps; anything in between is rounded down
        obs.onBreathing("Comfortable")
        obs.save()
        assertTrue(obs.state.value.saved)
        assertEquals(7, env.careRecordDao.rows.single().painScore)

        val noteId = f.noteByNurse("First wording")
        val amend = CareRecordEditorViewModel(env.careRecords, f.onTeam, null, noteId)
        assertEquals("First wording", amend.state.value.text) // starts from the current text
        amend.onText("Second wording")
        amend.save()
        assertTrue(amend.state.value.saved)
        val history = historyVm(noteId).state.value
        assertEquals(listOf(2, 1), history.versions.map { it.version }) // newest first on screen
    }

    @Test
    fun editor_showsValidationError_andSavesNothing() = runBlocking {
        f.asNurse()
        val vm = CareRecordEditorViewModel(env.careRecords, f.onTeam, CareRecordType.NOTE, null)
        vm.save()
        assertFalse(vm.state.value.saved)
        assertTrue(vm.state.value.error != null)
        assertTrue(env.careRecordDao.rows.isEmpty())
    }

    @Test
    fun clinician_createsAndEditsPlan_withEndOfLifePreferences() = runBlocking {
        f.asClinician()
        val vm = planVm()
        assertNull(vm.state.value.current)
        assertTrue(vm.state.value.canEdit)
        vm.startEditing()
        vm.onGoals("Comfort at home")
        vm.onPlace(PlaceOfCare.HOME)
        vm.onWishes("Synthetic wishes")
        vm.save()
        assertEquals(PlaceOfCare.HOME, vm.state.value.plan?.preferredPlaceOfCare)
        assertEquals(1, vm.state.value.current?.version)

        vm.startEditing()
        vm.onPlace(PlaceOfCare.HOSPICE)
        vm.save()
        assertEquals(2, vm.state.value.current?.version)
        assertEquals("Synthetic wishes", vm.state.value.plan?.endOfLifeWishes)

        f.asNurse()
        assertEquals(PlaceOfCare.HOSPICE, planVm().state.value.plan?.preferredPlaceOfCare) // nurse reads it
    }

    @Test
    fun nurseOffTeam_typedRoute_showsNoAccess() = runBlocking {
        f.env.loginAs(Role.NURSE, "nurse-2")
        assertTrue(timelineVm().state.value.accessDenied)
        assertTrue(timelineVm(f.offTeam).state.value.records.isEmpty()) // own patient: allowed, just empty
        assertFalse(timelineVm(f.offTeam).state.value.accessDenied)
    }
}
