package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.AppointmentRow
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.AppointmentType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The US-12 rule, case by case. Times are in minutes for readability:
 * the existing booking is nurse "n1" with patient "p1" from 10:00 to 11:00.
 */
class ConflictCheckerTest {

    private fun t(hh: Int, mm: Int = 0) = (hh * 60L + mm) * 60_000L

    private fun existing(
        id: String = "a1",
        staffId: String = "n1",
        patientId: String = "p1",
        start: Long = t(10),
        end: Long = t(11),
        status: AppointmentStatus = AppointmentStatus.BOOKED,
    ) = AppointmentRow(id, patientId, "Test", "Patient", staffId, "Test Nurse", start, end,
        AppointmentType.HOME_VISIT, "Test location", status)

    private fun slot(start: Long, end: Long, staffId: String = "n1", patientId: String = "p1") =
        Slot(staffId, patientId, start, end)

    private fun clashes(slot: Slot, row: AppointmentRow = existing(), excludeId: String? = null) =
        ConflictChecker.clashes(slot, row, excludeId)

    @Test fun overlapAtStart_clashes() = assertTrue(clashes(slot(t(9, 30), t(10, 30))))

    @Test fun overlapAtEnd_clashes() = assertTrue(clashes(slot(t(10, 30), t(11, 30))))

    @Test fun inside_clashes() = assertTrue(clashes(slot(t(10, 15), t(10, 45))))

    @Test fun enclosing_clashes() = assertTrue(clashes(slot(t(9), t(12))))

    @Test fun sameTimes_clashes() = assertTrue(clashes(slot(t(10), t(11))))

    @Test fun backToBefore_allowed() = assertFalse(clashes(slot(t(9), t(10))))

    @Test fun backToBackAfter_allowed() = assertFalse(clashes(slot(t(11), t(12))))

    @Test fun cancelledIsIgnored() =
        assertFalse(clashes(slot(t(10), t(11)), existing(status = AppointmentStatus.CANCELLED)))

    @Test fun completedStillCounts() =
        assertTrue(clashes(slot(t(10), t(11)), existing(status = AppointmentStatus.COMPLETED)))

    @Test fun sameStaffDifferentPatient_clashes() =
        assertTrue(clashes(slot(t(10, 30), t(11, 30), patientId = "p2")))

    @Test fun samePatientDifferentStaff_clashes() =
        assertTrue(clashes(slot(t(10, 30), t(11, 30), staffId = "n2")))

    @Test fun differentStaffAndPatient_allowed() =
        assertFalse(clashes(slot(t(10), t(11), staffId = "n2", patientId = "p2")))

    @Test fun editIgnoresItsOwnRow() =
        assertFalse(clashes(slot(t(10, 10), t(11, 10)), existing(id = "a1"), excludeId = "a1"))

    @Test fun editStillClashesWithOthers() =
        assertTrue(clashes(slot(t(10, 10), t(11, 10)), existing(id = "a2"), excludeId = "a1"))

    @Test
    fun conflictsFor_filtersCandidatesWithTheRule() = runTest {
        // The lambda stands in for the DAO and returns every row unfiltered, so this
        // checks that ConflictChecker applies the rule to whatever the query gives it.
        val rows = listOf(
            existing(id = "clash"),
            existing(id = "cancelled", status = AppointmentStatus.CANCELLED),
            existing(id = "later", start = t(11), end = t(12)),
            existing(id = "other", staffId = "n9", patientId = "p9"),
        )
        val checker = ConflictChecker { _, _ -> rows }
        assertEquals(listOf("clash"), checker.conflictsFor(slot(t(10), t(11))).map { it.id })
    }
}
