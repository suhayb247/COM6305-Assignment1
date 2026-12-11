package com.eastwest.hospicecare.data

import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.domain.CarePlanInput
import com.eastwest.hospicecare.domain.ObservationInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * US-15 (and threat T03, MUC-08): amending creates a new version linked to the
 * original, the original never changes, and every version stays viewable with
 * its own author and time. CareRecordDaoAppendOnlyTest checks there is no
 * update or delete method at all.
 */
class CareRecordVersioningTest {

    private val f = CareRecordTestFixture()
    private val repo get() = f.repo
    private val dao get() = f.env.careRecordDao

    @Before
    fun setUp() = runTest { f.setUp() }

    @Test
    fun amendment_createsVersion2_linkedToVersion1_andLeavesTheOriginalUnchanged() = runTest {
        val v1Id = f.noteByNurse("Synthetic note: settled")
        val original = dao.findById(v1Id)!!
        f.base.clock.advanceMinutes(30)
        f.asClinician()

        val v2Id = f.saved(repo.amendEntry(v1Id, "Synthetic note: settled, family informed"))

        val v2 = dao.findById(v2Id)!!
        assertEquals(2, v2.version)
        assertEquals(v1Id, v2.supersedesId)
        assertEquals(original.patientId, v2.patientId)
        assertEquals(CareRecordType.NOTE, v2.type)
        assertEquals("clinician-1", v2.authorId) // the amender, not the original author
        assertEquals(original.createdAt + 30 * 60_000L, v2.createdAt)
        assertEquals("version 1 is exactly as it was", original, dao.findById(v1Id))
        assertEquals(2, dao.rows.size)
    }

    @Test
    fun history_returnsEveryVersionInOrder_withAuthorAndTime_fromAnyVersion() = runTest {
        val v1 = f.noteByNurse("Version one")
        f.base.clock.advanceMinutes(5)
        f.asClinician()
        val v2 = f.saved(repo.amendEntry(v1, "Version two"))
        f.base.clock.advanceMinutes(5)
        f.asNurse()
        val v3 = f.saved(repo.amendEntry(v2, "Version three"))

        for (start in listOf(v1, v2, v3)) {
            val history = repo.history(start)
            assertEquals(listOf(v1, v2, v3), history.map { it.id })
            assertEquals(listOf(1, 2, 3), history.map { it.version })
            assertEquals(listOf("Version one", "Version two", "Version three"), history.map { it.content })
            assertEquals(listOf("nurse-1", "clinician-1", "nurse-1"), history.map { it.authorId })
            assertEquals("Test clinician-1", history[1].authorName)
            assertTrue("times increase", history.zipWithNext().all { (a, b) -> a.createdAt < b.createdAt })
        }
    }

    @Test
    fun timeline_showsOnlyTheLatestVersion_newestFirst_andFiltersByType() = runTest {
        val note = f.noteByNurse("Old wording")
        f.base.clock.advanceMinutes(1)
        f.observationByHca(pain = 6)
        f.base.clock.advanceMinutes(1)
        f.asNurse()
        f.saved(repo.amendEntry(note, "New wording"))

        val all = repo.observeTimeline(f.onTeam).first()
        assertEquals(listOf("New wording"), all.filter { it.type == CareRecordType.NOTE }.map { it.content })
        assertEquals(listOf(CareRecordType.NOTE, CareRecordType.OBSERVATION), all.map { it.type }) // newest first
        val observations = repo.observeTimeline(f.onTeam, CareRecordType.OBSERVATION).first()
        assertEquals(listOf(6), observations.map { it.painScore })
    }

    @Test
    fun onlyTheLatestVersionCanBeAmended_soHistoryNeverForks() = runTest {
        val v1 = f.noteByNurse()
        f.saved(repo.amendEntry(v1, "Second"))
        val again = repo.amendEntry(v1, "A rival second version")
        assertTrue(again is CareRecordResult.Rejected)
        assertEquals(2, dao.rows.size)
    }

    @Test
    fun observations_cannotBeAmended() = runTest {
        val obs = f.observationByHca()
        f.asNurse()
        assertTrue(repo.amendEntry(obs, "Changed") is CareRecordResult.Rejected)
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun carePlan_isVersionedToo_andAStaleEditIsRejected() = runTest {
        f.asClinician()
        assertNull(repo.getCarePlan(f.onTeam))
        val v1 = f.saved(repo.saveCarePlan(f.onTeam, CarePlanInput("Comfort first"), basedOnId = null))
        val v2 = f.saved(repo.saveCarePlan(f.onTeam, CarePlanInput("Comfort and mobility"), basedOnId = v1))

        // A second clinician still editing from version 1 must not overwrite version 2.
        assertTrue(repo.saveCarePlan(f.onTeam, CarePlanInput("Stale edit"), basedOnId = v1) is CareRecordResult.Rejected)
        // Nor can anyone start a "first" plan when one exists.
        assertTrue(repo.saveCarePlan(f.onTeam, CarePlanInput("Another plan"), basedOnId = null) is CareRecordResult.Rejected)

        assertEquals(listOf(v1, v2), repo.history(v2).map { it.id })
        assertEquals(v2, repo.getCarePlan(f.onTeam)!!.id)
        assertTrue("the plan is not in the timeline", repo.observeTimeline(f.onTeam).first().isEmpty())
    }

    @Test
    fun invalidInput_writesNothing() = runTest {
        f.asNurse()
        assertTrue(repo.addEntry(f.onTeam, CareRecordType.NOTE, "  ") is CareRecordResult.Rejected)
        assertTrue(repo.addEntry(f.onTeam, CareRecordType.NOTE, "x".repeat(2001)) is CareRecordResult.Rejected)
        assertTrue(repo.addObservation(f.onTeam, ObservationInput(painScore = 11)) is CareRecordResult.Rejected)
        assertTrue(repo.addObservation(f.onTeam, ObservationInput(painScore = -1)) is CareRecordResult.Rejected)
        f.saved(repo.addObservation(f.onTeam, ObservationInput(painScore = 0)))
        f.saved(repo.addObservation(f.onTeam, ObservationInput(painScore = 10)))
        val note = f.saved(repo.addEntry(f.onTeam, CareRecordType.NOTE, "x".repeat(2000)))
        assertTrue(repo.amendEntry(note, "") is CareRecordResult.Rejected)
        assertEquals(3, dao.rows.size)
    }
}
