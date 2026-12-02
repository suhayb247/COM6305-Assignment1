package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.dao.NextOfKinDao
import com.eastwest.hospicecare.data.dao.PatientDao
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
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
class FakePatientDao(private val kin: FakeNextOfKinDao) : PatientDao {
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
