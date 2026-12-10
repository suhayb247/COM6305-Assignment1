package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.NextOfKinDetails
import com.eastwest.hospicecare.data.PatientDetails
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.SaveResult
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.ui.patients.PatientDetailViewModel
import com.eastwest.hospicecare.ui.patients.PatientListViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/** US-04 (list), US-05 (archive hides, never deletes). Synthetic data only. */
class PatientListViewModelTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val clock = MutableClock()
    private lateinit var kinDao: FakeNextOfKinDao
    private lateinit var patientDao: FakePatientDao
    private lateinit var repository: PatientRepository
    private lateinit var vm: PatientListViewModel
    private lateinit var env: PatientTestEnv

    @Before
    fun setUp() {
        env = PatientTestEnv(clock)
        env.loginAs(Role.RECEPTIONIST) // sees all active patients and can archive
        kinDao = env.kinDao
        patientDao = env.patientDao
        repository = env.repository
        vm = PatientListViewModel(repository, env.sessionManager, env.policy)
    }

    private suspend fun register(first: String, last: String, nhs: String): String {
        val result = repository.register(
            PatientDetails(first, last, nhs, LocalDate.of(1940, 1, 1), "07700 900123", "1 Sample Street",
                LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 25)),
            NextOfKinDetails("Kin Example", "Daughter", "07700 900456"),
        )
        return (result as SaveResult.Saved).patientId
    }

    /** The list only updates while someone is watching it, as the screen would be. */
    private fun kotlinx.coroutines.test.TestScope.watchList() =
        backgroundScope.launch(mainRule.dispatcher) { vm.patients.collect {} }

    @Test
    fun listShowsActivePatientsSortedByLastName() = runTest {
        watchList()
        register("Bilal", "Sample", "9990000018")
        register("Ada", "Example", "9990000026")
        assertEquals(listOf("Example, Ada", "Sample, Bilal"), vm.patients.value.map { it.name })
    }

    @Test
    fun archivingHidesThePatientFromTheListButKeepsTheRecord() = runTest {
        watchList()
        val keep = register("Ada", "Example", "9990000018")
        val archive = register("Bilal", "Sample", "9990000026")
        assertEquals(2, vm.patients.value.size)

        // Archive through the detail screen's ViewModel, as a user would.
        PatientDetailViewModel(repository, archive, env.policy, env.sessionManager).archive(PatientStatus.DISCHARGED)

        assertEquals(listOf(keep), vm.patients.value.map { it.id })
        // No hard delete: the row is still there, only its status changed.
        assertEquals(PatientStatus.DISCHARGED, patientDao.rows.getValue(archive).status)
        assertEquals(2, patientDao.rows.size)
    }

    @Test
    fun deceasedPatientsAreAlsoHidden() = runTest {
        watchList()
        val id = register("Ada", "Example", "9990000018")
        repository.archive(id, PatientStatus.DECEASED)
        assertTrue(vm.patients.value.isEmpty())
    }

    @Test
    fun searchFiltersByNameIgnoringCaseAndOrder() = runTest {
        watchList()
        register("Ada", "Example", "9990000018")
        register("Bilal", "Sample", "9990000026")

        vm.onQueryChange("ada")
        assertEquals(listOf("Example, Ada"), vm.patients.value.map { it.name })

        vm.onQueryChange("example ada") // "last first" order also matches
        assertEquals(1, vm.patients.value.size)

        vm.onQueryChange("  ")
        assertEquals(2, vm.patients.value.size)

        vm.onQueryChange("zzz")
        assertTrue(vm.patients.value.isEmpty())
    }
}
