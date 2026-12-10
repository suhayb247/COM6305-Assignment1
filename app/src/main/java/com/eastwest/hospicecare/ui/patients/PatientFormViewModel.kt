package com.eastwest.hospicecare.ui.patients

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.NextOfKinDetails
import com.eastwest.hospicecare.data.PatientDetails
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.SaveResult
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.Validators
import com.eastwest.hospicecare.ui.common.errorOrNull
import com.eastwest.hospicecare.ui.common.formatEpochDay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

/** Every input on the form, in screen order. */
enum class PatientField {
    FIRST_NAME, LAST_NAME, NHS_NUMBER, DATE_OF_BIRTH, PHONE, ADDRESS,
    REFERRAL_DATE, ADMISSION_DATE,
    NOK_NAME, NOK_RELATIONSHIP, NOK_PHONE,
}

data class PatientFormUiState(
    val isEdit: Boolean = false,
    val loading: Boolean = false,
    /** Shown read-only when editing; generated on first save when registering. */
    val hospiceNumber: String? = null,
    val values: Map<PatientField, String> = PatientField.entries.associateWith { "" },
    val touched: Set<PatientField> = emptySet(),
    val errors: Map<PatientField, String> = emptyMap(),
    /** Set when the repository reports the NHS number belongs to another patient. */
    val duplicateNhsError: String? = null,
    val saving: Boolean = false,
    val savedPatientId: String? = null,
    /** The repository (or the role) does not allow this form: show the neutral message. */
    val accessDenied: Boolean = false,
    /** Clinicians and Nurses may edit demographics but only read next of kin (matrix). */
    val canEditNextOfKin: Boolean = true,
) {
    fun value(field: PatientField) = values.getValue(field)

    /**
     * Errors appear only once the user has typed in a field, so a new blank form
     * is not covered in red. The duplicate message always shows once it is known.
     */
    fun visibleError(field: PatientField): String? =
        if (field == PatientField.NHS_NUMBER && duplicateNhsError != null) duplicateNhsError
        else if (field in touched) errors[field]
        else null

    /** US-06: Save stays disabled until every field is valid. */
    val canSave: Boolean
        get() = errors.isEmpty() && duplicateNhsError == null && !saving && !loading
}

/**
 * Register (patientId == null) or edit (patientId != null) a patient and their
 * next of kin (US-03, US-05). Every field is checked with the domain Validators,
 * the same rules any other entry point would use (SR-09).
 */
class PatientFormViewModel(
    private val repository: PatientRepository,
    private val clock: Clock,
    private val patientId: String?,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
) : ViewModel() {

    private fun can(permission: Permission): Boolean =
        sessionManager.current.value?.let { policy.scopeFor(it.role, permission) } != null

    // A role that can never use this form (for example a Nurse typing the register
    // route) sees "no access" straight away. Save is still checked by the repository.
    private val allowedForRole = can(if (patientId == null) Permission.PATIENT_CREATE else Permission.PATIENT_UPDATE)

    private val _state = MutableStateFlow(
        PatientFormUiState(
            isEdit = patientId != null,
            loading = patientId != null && allowedForRole,
            accessDenied = !allowedForRole,
            canEditNextOfKin = can(Permission.NEXT_OF_KIN_UPDATE),
        ).let { it.copy(errors = validate(it.values)) },
    )
    val state: StateFlow<PatientFormUiState> = _state.asStateFlow()

    init {
        if (patientId != null && allowedForRole) load(patientId)
    }

    private fun load(id: String) = viewModelScope.launch {
        val (patient, kin) = try {
            val found = repository.getPatient(id) ?: return@launch
            found to repository.getNextOfKin(id).firstOrNull()
        } catch (e: AccessDeniedException) {
            _state.update { it.copy(loading = false, accessDenied = true) }
            return@launch
        }
        val values = mapOf(
            PatientField.FIRST_NAME to patient.firstName,
            PatientField.LAST_NAME to patient.lastName,
            PatientField.NHS_NUMBER to patient.nhsFormatNumber,
            PatientField.DATE_OF_BIRTH to formatEpochDay(patient.dateOfBirth),
            PatientField.PHONE to patient.phone,
            PatientField.ADDRESS to patient.address,
            PatientField.REFERRAL_DATE to formatEpochDay(patient.referralDate),
            PatientField.ADMISSION_DATE to formatEpochDay(patient.admissionDate),
            PatientField.NOK_NAME to kin?.name.orEmpty(),
            PatientField.NOK_RELATIONSHIP to kin?.relationship.orEmpty(),
            PatientField.NOK_PHONE to kin?.phone.orEmpty(),
        )
        _state.update {
            it.copy(loading = false, hospiceNumber = patient.hospiceNumber, values = values, errors = validate(values))
        }
    }

    fun onChange(field: PatientField, value: String) {
        _state.update {
            val values = it.values + (field to value)
            it.copy(
                values = values,
                touched = it.touched + field,
                errors = validate(values),
                // Editing the NHS number clears the "already registered" message.
                duplicateNhsError = if (field == PatientField.NHS_NUMBER) null else it.duplicateNhsError,
            )
        }
    }

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        _state.update { it.copy(saving = true) }

        // Safe to use !! here: canSave is true, so every date already parsed successfully.
        val details = PatientDetails(
            firstName = s.value(PatientField.FIRST_NAME),
            lastName = s.value(PatientField.LAST_NAME),
            nhsFormatNumber = s.value(PatientField.NHS_NUMBER),
            dateOfBirth = Validators.parseUkDate(s.value(PatientField.DATE_OF_BIRTH))!!,
            phone = s.value(PatientField.PHONE),
            address = s.value(PatientField.ADDRESS),
            referralDate = Validators.parseUkDate(s.value(PatientField.REFERRAL_DATE))!!,
            admissionDate = Validators.parseUkDate(s.value(PatientField.ADMISSION_DATE))!!,
        )
        val kin = NextOfKinDetails(
            name = s.value(PatientField.NOK_NAME),
            relationship = s.value(PatientField.NOK_RELATIONSHIP),
            phone = s.value(PatientField.NOK_PHONE),
        )

        viewModelScope.launch {
            val result = try {
                if (patientId == null) repository.register(details, kin)
                else repository.update(patientId, details, kin)
            } catch (e: AccessDeniedException) {
                // Clear the form values too: nothing stays on screen after a denial.
                _state.value = PatientFormUiState(isEdit = patientId != null, accessDenied = true)
                return@launch
            }
            _state.update {
                when (result) {
                    is SaveResult.Saved -> it.copy(saving = false, savedPatientId = result.patientId)
                    SaveResult.DuplicateNhsNumber -> it.copy(saving = false, duplicateNhsError = DUPLICATE_NHS)
                }
            }
        }
    }

    /** Runs every Validators rule over the current values; an empty map means "valid". */
    private fun validate(values: Map<PatientField, String>): Map<PatientField, String> {
        val today = LocalDate.now(clock)
        fun v(field: PatientField) = values.getValue(field).trim()

        val errors = mutableMapOf<PatientField, String?>()
        errors[PatientField.FIRST_NAME] = Validators.validateName(v(PatientField.FIRST_NAME)).errorOrNull()
        errors[PatientField.LAST_NAME] = Validators.validateName(v(PatientField.LAST_NAME)).errorOrNull()
        errors[PatientField.NHS_NUMBER] = Validators.validateNhsNumber(v(PatientField.NHS_NUMBER)).errorOrNull()
        errors[PatientField.PHONE] = Validators.validateUkPhone(v(PatientField.PHONE)).errorOrNull()
        errors[PatientField.ADDRESS] = Validators.validateAddress(v(PatientField.ADDRESS)).errorOrNull()
        errors[PatientField.NOK_NAME] = Validators.validateName(v(PatientField.NOK_NAME)).errorOrNull()
        errors[PatientField.NOK_RELATIONSHIP] =
            Validators.validateName(v(PatientField.NOK_RELATIONSHIP)).errorOrNull()
        errors[PatientField.NOK_PHONE] = Validators.validateUkPhone(v(PatientField.NOK_PHONE)).errorOrNull()

        val dob = Validators.parseUkDate(v(PatientField.DATE_OF_BIRTH))
        errors[PatientField.DATE_OF_BIRTH] = Validators.validateDateText(v(PatientField.DATE_OF_BIRTH)).errorOrNull()
            ?: Validators.validateDateOfBirth(dob!!, today).errorOrNull()

        // Referral on its own: a real date, not in the future. Checking the pair
        // (referral, referral) uses the same Validators rule for "not in the future".
        val referral = Validators.parseUkDate(v(PatientField.REFERRAL_DATE))
        errors[PatientField.REFERRAL_DATE] = Validators.validateDateText(v(PatientField.REFERRAL_DATE)).errorOrNull()
            ?: Validators.validateAdmissionDates(referral!!, referral, today).errorOrNull()

        // Admission: a real date, not in the future, and not before a valid referral date.
        val admission = Validators.parseUkDate(v(PatientField.ADMISSION_DATE))
        errors[PatientField.ADMISSION_DATE] = Validators.validateDateText(v(PatientField.ADMISSION_DATE)).errorOrNull()
            ?: when {
                admission!!.isAfter(today) -> "Admission date cannot be in the future"
                referral != null && errors[PatientField.REFERRAL_DATE] == null ->
                    Validators.validateAdmissionDates(referral, admission, today).errorOrNull()
                else -> null
            }

        // Keep only the fields that have an error message.
        return errors.mapNotNull { (field, message) -> message?.let { field to it } }.toMap()
    }

    companion object {
        const val DUPLICATE_NHS = "A patient with this NHS-format number is already registered"
    }
}
