package com.eastwest.hospicecare.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.eastwest.hospicecare.data.entity.Appointment
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.AppointmentType
import com.eastwest.hospicecare.data.entity.CareTeam
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import com.eastwest.hospicecare.data.entity.StaffStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the real conflict and list SQL in AppointmentDao on SQLite (instrumented).
 * The JVM unit tests check ConflictChecker's rule; this checks that the query
 * returns the same rows, so the two layers agree. In-memory database, synthetic
 * data, nothing written to disk.
 */
@RunWith(AndroidJUnit4::class)
class AppointmentDaoTest {

    private lateinit var db: AppDatabase
    private val dao get() = db.appointmentDao()

    // Minutes, for readability. The existing booking is n1 with p1, 10:00-11:00.
    private fun t(hh: Int, mm: Int = 0) = (hh * 60L + mm) * 60_000L

    @Before
    fun setUp() = runBlocking<Unit> {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java,
        ).build()
        listOf("n1" to Role.NURSE, "n2" to Role.NURSE, "r1" to Role.RECEPTIONIST).forEach { (id, role) ->
            db.staffDao().insert(
                Staff(id = id, username = id, email = "$id@example.test", displayName = "Test $id", role = role,
                    status = StaffStatus.ACTIVE, passwordHash = "x", salt = "x", createdAt = 0, updatedAt = 0),
            )
        }
        listOf("p1" to "9990000018", "p2" to "9990000026").forEachIndexed { i, (id, nhs) ->
            db.patientDao().insert(
                Patient(id = id, hospiceNumber = "HC-00000$i", nhsFormatNumber = nhs, firstName = "Test",
                    lastName = "Patient$i", dateOfBirth = 0, phone = "07700900000", address = "1 Test St",
                    referralDate = 0, admissionDate = 0, status = PatientStatus.ACTIVE, createdAt = 0, updatedAt = 0),
            )
        }
        dao.insert(appointment("a1", "p1", "n1", t(10), t(11)))
        dao.insert(appointment("cancelled", "p1", "n1", t(10), t(11), AppointmentStatus.CANCELLED))
    }

    @After
    fun tearDown() = db.close()

    private fun appointment(
        id: String, patientId: String, staffId: String, start: Long, end: Long,
        status: AppointmentStatus = AppointmentStatus.BOOKED,
    ) = Appointment(id, patientId, staffId, start, end, AppointmentType.HOME_VISIT, "Test location", status, "r1", 0, 0)

    private fun clashIds(staffId: String, patientId: String, start: Long, end: Long, excludeId: String? = null) =
        runBlocking { dao.findClashes(staffId, patientId, start, end, excludeId).map { it.id } }

    @Test
    fun overlapsClash_cancelledIgnored() {
        assertEquals(listOf("a1"), clashIds("n1", "p1", t(9, 30), t(10, 30))) // at start
        assertEquals(listOf("a1"), clashIds("n1", "p1", t(10, 30), t(11, 30))) // at end
        assertEquals(listOf("a1"), clashIds("n1", "p1", t(10, 15), t(10, 45))) // inside
        assertEquals(listOf("a1"), clashIds("n1", "p1", t(9), t(12))) // enclosing
    }

    @Test
    fun backToBack_allowed() {
        assertEquals(emptyList<String>(), clashIds("n1", "p1", t(9), t(10)))
        assertEquals(emptyList<String>(), clashIds("n1", "p1", t(11), t(12)))
    }

    @Test
    fun staffOrPatient_eachClash() {
        assertEquals(listOf("a1"), clashIds("n1", "p2", t(10), t(11))) // same staff
        assertEquals(listOf("a1"), clashIds("n2", "p1", t(10), t(11))) // same patient
        assertEquals(emptyList<String>(), clashIds("n2", "p2", t(10), t(11))) // neither
    }

    @Test
    fun edit_ignoresItsOwnRow() {
        assertEquals(emptyList<String>(), clashIds("n1", "p1", t(10, 10), t(11, 10), excludeId = "a1"))
    }

    @Test
    fun scopedLists() = runBlocking<Unit> {
        dao.insert(appointment("a2", "p2", "n2", t(12), t(13)))
        db.careTeamDao().insert(CareTeam("p2", "n1"))
        val all = Long.MIN_VALUE
        val end = Long.MAX_VALUE
        assertEquals(setOf("a1", "a2", "cancelled"), dao.observeAll(all, end, null).first().map { it.id }.toSet())
        assertEquals(listOf("a2"), dao.observeForCareTeam("n1", all, end, null).first().map { it.id })
        assertEquals(setOf("a1", "cancelled"), dao.observeOwn("n1", all, end, null).first().map { it.id }.toSet())
        assertEquals(listOf("a2"), dao.observeAll(all, end, "p2").first().map { it.id })
        assertEquals(listOf("a2"), dao.observeAll(t(11, 30), t(14), null).first().map { it.id })
    }
}
