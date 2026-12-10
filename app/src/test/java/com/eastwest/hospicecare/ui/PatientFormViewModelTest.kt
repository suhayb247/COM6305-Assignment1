package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.MutableClock
import com.eastwest.hospicecare.ui.patients.PatientField
import com.eastwest.hospicecare.ui.patients.PatientFormViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

/**
 * US-03, US-05, US-06: form validation state and duplicate NHS-format numbers.
 * Today is fixed at 02/12/2026 by the clock. All data is synthetic.
 */
class PatientFormViewModelTest {

    @get:Rule val mainRule = MainDispatcherRule()

    private val clock = MutableClock() // 2026-12-02 09:00 UTC
    private lateinit var kinDao: FakeNextOfKinDao
    private lateinit var patientDao: FakePatientDao
    private lateinit var repository: PatientRepository
    private lateinit var env: PatientTestEnv

    private val valid = mapOf(
        PatientField.FIRST_NAME to "Ada",
        PatientField.LAST_NAME to "Example",
        PatientField.NHS_NUMBER to "999 000 0018",
        PatientField.DATE_OF_BIRTH to "14/03/1941",
        PatientField.PHONE to "07700 900123",
        PatientField.ADDRESS to "1 Sample Street, Leeds",
        PatientField.REFERRAL_DATE to "20/11/2026",
        PatientField.ADMISSION_DATE to "25/11/2026",
        PatientField.NOK_NAME to "Ben Example",
        PatientField.NOK_RELATIONSHIP to "Son",
        PatientField.NOK_PHONE to "07700 900456",
    )

    @Before
    fun setUp() {
        env = PatientTestEnv(clock)
        env.loginAs(Role.RECEPTIONIST) // registers and edits patients (RBAC matrix)
        kinDao = env.kinDao
        patientDao = env.patientDao
        repository = env.repository
    }

    private fun newForm(id: String? = null) =
        PatientFormViewModel(repository, clock, id, env.policy, env.sessionManager)

    private fun PatientFormViewModel.fill(values: Map<PatientField, String>) =
        values.forEach { (field, value) -> onChange(field, value) }

    private fun registerValid(overrides: Map<PatientField, String> = emptyMap()): String {
        val vm = newForm().apply { fill(valid + overrides) }
        vm.save()
        return requireNotNull(vm.state.value.savedPatientId) { "expected save to succeed" }
    }

    // ---- Save enabled / disabled (US-06) -------------------------------------

    @Test
    fun saveIsDisabledOnANewEmptyForm() {
        assertFalse(newForm().state.value.canSave)
    }

    @Test
    fun saveIsEnabledOnlyWhenEveryFieldIsValid() {
        val vm = newForm()
        val fields = valid.entries.toList()
        fields.dropLast(1).forEach { (f, v) -> vm.onChange(f, v) }
        assertFalse("one field still empty", vm.state.value.canSave)
        vm.onChange(fields.last().key, fields.last().value)
        assertTrue(vm.state.value.canSave)
    }

    @Test
    fun anySingleInvalidFieldDisablesSave() {
        val invalid = mapOf(
            PatientField.FIRST_NAME to "Ada2",
            PatientField.LAST_NAME to "' OR 1=1 --", // MUC-04
            PatientField.NHS_NUMBER to "9990000019", // wrong check digit
            PatientField.DATE_OF_BIRTH to "31/02/1941", // impossible date
            PatientField.PHONE to "12345",
            PatientField.ADDRESS to "<script>",
            PatientField.REFERRAL_DATE to "03/12/2026", // tomorrow
            PatientField.ADMISSION_DATE to "19/11/2026", // before referral
            PatientField.NOK_NAME to "",
            PatientField.NOK_RELATIONSHIP to "Son;",
            PatientField.NOK_PHONE to "+15551234567",
        )
        invalid.forEach { (field, bad) ->
            val vm = newForm().apply { fill(valid) }
            vm.onChange(field, bad)
            assertFalse("expected Save disabled for $field", vm.state.value.canSave)
            assertNotNull("expected inline error for $field", vm.state.value.visibleError(field))
        }
    }

    @Test
    fun errorsAppearOnlyAfterTheUserTypesInAField() {
        val vm = newForm()
        assertNull(vm.state.value.visibleError(PatientField.FIRST_NAME)) // blank new form: no red
        vm.onChange(PatientField.FIRST_NAME, "Ada2")
        assertNotNull(vm.state.value.visibleError(PatientField.FIRST_NAME))
        vm.onChange(PatientField.FIRST_NAME, "Ada")
        assertNull(vm.state.value.visibleError(PatientField.FIRST_NAME))
    }

    @Test
    fun admissionBeforeReferral_isReportedOnTheAdmissionField() {
        val vm = newForm().apply { fill(valid) }
        vm.onChange(PatientField.ADMISSION_DATE, "19/11/2026")
        assertEquals(
            "Admission date cannot be before the referral date",
            vm.state.value.visibleError(PatientField.ADMISSION_DATE),
        )
        assertNull(vm.state.value.visibleError(PatientField.REFERRAL_DATE))
    }

    @Test
    fun sameDayReferralAndAdmission_todayIsAllowed() {
        val vm = newForm().apply { fill(valid) }
        vm.onChange(PatientField.REFERRAL_DATE, "02/12/2026")
        vm.onChange(PatientField.ADMISSION_DATE, "02/12/2026")
        assertTrue(vm.state.value.canSave)
    }

    // ---- Register -----------------------------------------------------------

    @Test
    fun register_savesPatientWithGeneratedHospiceNumberAndNextOfKin() {
        val id = registerValid()
        val saved = patientDao.rows.getValue(id)
        assertTrue(saved.hospiceNumber.matches(Regex("HC-\\d{6}")))
        assertEquals("9990000018", saved.nhsFormatNumber) // stored without spaces
        assertEquals(LocalDate.of(1941, 3, 14).toEpochDay(), saved.dateOfBirth)
        assertEquals("Ben Example", kinDao.rows.values.single().name)
        assertEquals(id, kinDao.rows.values.single().patientId)
    }

    @Test
    fun duplicateNhsNumber_isBlockedWithAClearMessage() {
        registerValid()

        // Same number typed differently (no spaces) is still the same number.
        val vm = newForm().apply {
            fill(valid + (PatientField.FIRST_NAME to "Other") + (PatientField.NHS_NUMBER to "9990000018"))
        }
        vm.save()

        val s = vm.state.value
        assertNull(s.savedPatientId)
        assertEquals(PatientFormViewModel.DUPLICATE_NHS, s.visibleError(PatientField.NHS_NUMBER))
        assertFalse(s.canSave)
        assertEquals(1, patientDao.rows.size) // nothing written
        assertEquals(1, kinDao.rows.size) // not even the next of kin

        // Changing the number clears the message and allows saving again.
        vm.onChange(PatientField.NHS_NUMBER, "999 000 0026")
        assertNull(vm.state.value.duplicateNhsError)
        assertTrue(vm.state.value.canSave)
    }

    // ---- Edit (US-05) -------------------------------------------------------

    @Test
    fun edit_loadsExistingValuesAndHospiceNumber() {
        val id = registerValid()
        val s = newForm(id).state.value
        assertTrue(s.isEdit)
        assertEquals(patientDao.rows.getValue(id).hospiceNumber, s.hospiceNumber)
        assertEquals("9990000018", s.value(PatientField.NHS_NUMBER))
        assertEquals("14/03/1941", s.value(PatientField.DATE_OF_BIRTH))
        assertEquals("Son", s.value(PatientField.NOK_RELATIONSHIP))
        assertTrue(s.canSave)
    }

    @Test
    fun edit_keepingTheirOwnNhsNumber_isNotADuplicate() {
        val id = registerValid()
        val vm = newForm(id)
        vm.onChange(PatientField.PHONE, "0113 496 0000")
        vm.onChange(PatientField.NOK_NAME, "Cara Example")
        vm.save()
        assertEquals(id, vm.state.value.savedPatientId)
        assertEquals("0113 496 0000", patientDao.rows.getValue(id).phone)
        assertEquals("Cara Example", kinDao.rows.values.single().name)
        assertEquals(1, kinDao.rows.size) // updated, not duplicated
    }

    @Test
    fun edit_toAnotherPatientsNhsNumber_isBlocked() {
        registerValid()
        val second = registerValid(mapOf(PatientField.NHS_NUMBER to "9990000026"))
        val vm = newForm(second)
        vm.onChange(PatientField.NHS_NUMBER, "9990000018")
        vm.save()
        assertEquals(PatientFormViewModel.DUPLICATE_NHS, vm.state.value.visibleError(PatientField.NHS_NUMBER))
        assertEquals("9990000026", patientDao.rows.getValue(second).nhsFormatNumber)
    }
}
