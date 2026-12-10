package com.eastwest.hospicecare.ui.appointments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.AppointmentDraft
import com.eastwest.hospicecare.data.AppointmentRepository
import com.eastwest.hospicecare.data.BookingResult
import com.eastwest.hospicecare.data.Clash
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.entity.AppointmentType
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.AppointmentField
import com.eastwest.hospicecare.domain.AppointmentRules
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.domain.Validators
import com.eastwest.hospicecare.ui.common.errorOrNull
import com.eastwest.hospicecare.ui.common.label
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock

data class AppointmentFormUiState(
    val isEdit: Boolean = false,
    val loading: Boolean = true,
    /** Patient and staff hold ids, TYPE holds the enum name, the rest are typed text. */
    val values: Map<AppointmentField, String> = AppointmentField.entries.associateWith { "" },
    val touched: Set<AppointmentField> = emptySet(),
    /** Errors found on this screen (format, required, times). */
    val errors: Map<AppointmentField, String> = emptyMap(),
    /** Errors the repository returned, for example an inactive staff member. Cleared on the next edit. */
    val serverErrors: Map<AppointmentField, String> = emptyMap(),
    /** US-12: the bookings this time clashes with. Nothing is saved while this is non-empty. */
    val clashes: List<String> = emptyList(),
    val message: String? = null,
    val patients: List<Choice> = emptyList(),
    val staff: List<Choice> = emptyList(),
    val saving: Boolean = false,
    val savedId: String? = null,
    val accessDenied: Boolean = false,
) {
    fun value(field: AppointmentField) = values.getValue(field)

    fun visibleError(field: AppointmentField): String? =
        serverErrors[field] ?: if (field in touched) errors[field] else null

    val canSave: Boolean get() = errors.isEmpty() && !saving && !loading
}

/**
 * Book (appointmentId == null) or edit an appointment (US-11, US-12).
 *
 * Format and time rules are checked here as the user types, so errors appear
 * inline. The repository checks them all again, plus RBAC, active staff and
 * clashes: this screen is a convenience, the repository is the control.
 */
class AppointmentFormViewModel(
    private val appointments: AppointmentRepository,
    private val patients: PatientRepository,
    private val clock: Clock,
    private val appointmentId: String?,
    initialPatientId: String?,
    policy: PolicyCheck,
    sessionManager: SessionManager,
) : ViewModel() {

    private val allowedForRole =
        sessionManager.current.value?.let { policy.scopeFor(it.role, Permission.APPOINTMENT_MANAGE) } != null

    // When editing, the start time already saved: keeping it is allowed even if it is now in the past.
    private var originalStart: Long? = null

    private val _state = MutableStateFlow(
        AppointmentFormUiState(
            isEdit = appointmentId != null,
            loading = allowedForRole,
            accessDenied = !allowedForRole,
        ).let { s ->
            val values = s.values + (AppointmentField.PATIENT to initialPatientId.orEmpty())
            s.copy(values = values, errors = validate(values))
        },
    )
    val state: StateFlow<AppointmentFormUiState> = _state.asStateFlow()

    init {
        if (allowedForRole) load()
    }

    private fun load() = viewModelScope.launch {
        try {
            val patientChoices = patients.observeActivePatients().first()
                .map { Choice(it.id, "${it.lastName}, ${it.firstName}") }
            val staffChoices = appointments.bookableStaff().map { Choice(it.staffId, "${it.displayName} (${it.role.label()})") }
            var values = _state.value.values
            if (appointmentId != null) {
                val row = appointments.getAppointment(appointmentId)
                originalStart = row.startTime
                values = mapOf(
                    AppointmentField.PATIENT to row.patientId,
                    AppointmentField.STAFF to row.staffId,
                    AppointmentField.DATE to formatDate(row.startTime, clock.zone),
                    AppointmentField.START to formatTime(row.startTime, clock.zone),
                    AppointmentField.END to formatTime(row.endTime, clock.zone),
                    AppointmentField.TYPE to row.type.name,
                    AppointmentField.LOCATION to row.location,
                )
            }
            _state.update {
                it.copy(loading = false, patients = patientChoices, staff = staffChoices, values = values, errors = validate(values))
            }
        } catch (e: AccessDeniedException) {
            _state.value = AppointmentFormUiState(isEdit = appointmentId != null, loading = false, accessDenied = true)
        }
    }

    fun onChange(field: AppointmentField, value: String) {
        _state.update {
            val values = it.values + (field to value)
            it.copy(
                values = values,
                touched = it.touched + field,
                errors = validate(values),
                serverErrors = it.serverErrors - field,
                clashes = emptyList(), // a changed booking needs a fresh clash check on save
                message = null,
            )
        }
    }

    fun save() {
        val s = _state.value
        if (!s.canSave) {
            _state.update { it.copy(touched = AppointmentField.entries.toSet()) } // show every error
            return
        }
        val (start, end) = times(s.values) ?: return
        val draft = AppointmentDraft(
            patientId = s.value(AppointmentField.PATIENT),
            staffId = s.value(AppointmentField.STAFF),
            start = start,
            end = end,
            type = AppointmentType.valueOf(s.value(AppointmentField.TYPE)),
            location = s.value(AppointmentField.LOCATION),
        )
        _state.update { it.copy(saving = true, clashes = emptyList(), message = null) }
        viewModelScope.launch {
            val result = try {
                if (appointmentId == null) appointments.book(draft) else appointments.reschedule(appointmentId, draft)
            } catch (e: AccessDeniedException) {
                _state.value = AppointmentFormUiState(isEdit = appointmentId != null, loading = false, accessDenied = true)
                return@launch
            }
            _state.update {
                when (result) {
                    is BookingResult.Saved -> it.copy(saving = false, savedId = result.appointmentId)
                    is BookingResult.Invalid -> it.copy(
                        saving = false, serverErrors = result.errors, touched = AppointmentField.entries.toSet(),
                    )
                    is BookingResult.Conflict -> it.copy(saving = false, clashes = result.clashes.map(::describe))
                    BookingResult.NotEditable -> it.copy(
                        saving = false, message = "This appointment can no longer be changed (cancelled, completed or visit started).",
                    )
                }
            }
        }
    }

    private fun describe(clash: Clash): String {
        val why = listOfNotNull(
            "same staff member".takeIf { clash.sameStaff },
            "same patient".takeIf { clash.samePatient },
        ).joinToString(" and ")
        return "${formatDate(clash.startTime, clock.zone)} ${formatTime(clash.startTime, clock.zone)}–" +
            "${formatTime(clash.endTime, clock.zone)}: ${clash.patientLabel} with ${clash.staffName} ($why)"
    }

    /** Start and end as epoch millis in the phone's time zone, or null if the inputs do not parse. */
    private fun times(values: Map<AppointmentField, String>): Pair<Long, Long>? {
        val date = Validators.parseUkDate(values.getValue(AppointmentField.DATE)) ?: return null
        val start = AppointmentRules.parseTime(values.getValue(AppointmentField.START)) ?: return null
        val end = AppointmentRules.parseTime(values.getValue(AppointmentField.END)) ?: return null
        val zone = clock.zone
        return date.atTime(start).atZone(zone).toInstant().toEpochMilli() to
            date.atTime(end).atZone(zone).toInstant().toEpochMilli()
    }

    private fun validate(values: Map<AppointmentField, String>): Map<AppointmentField, String> {
        fun v(field: AppointmentField) = values.getValue(field).trim()
        val errors = mutableMapOf<AppointmentField, String>()
        if (v(AppointmentField.PATIENT).isEmpty()) errors[AppointmentField.PATIENT] = "Choose a patient"
        if (v(AppointmentField.STAFF).isEmpty()) errors[AppointmentField.STAFF] = "Choose a staff member"
        if (v(AppointmentField.TYPE).isEmpty()) errors[AppointmentField.TYPE] = "Choose a type"
        Validators.validateDateText(v(AppointmentField.DATE)).errorOrNull()?.let { errors[AppointmentField.DATE] = it }
        if (AppointmentRules.parseTime(v(AppointmentField.START)) == null) {
            errors[AppointmentField.START] = "Enter a time as HH:MM, for example 09:30"
        }
        if (AppointmentRules.parseTime(v(AppointmentField.END)) == null) {
            errors[AppointmentField.END] = "Enter a time as HH:MM, for example 10:30"
        }
        AppointmentRules.validateLocation(v(AppointmentField.LOCATION)).errorOrNull()
            ?.let { errors[AppointmentField.LOCATION] = it }
        times(values)?.let { (start, end) ->
            // New bookings must not start in the past; an edit only if it moves the start.
            val checkNotPast = appointmentId == null || start != originalStart
            errors.putAll(AppointmentRules.validateTimes(start, end, clock.millis(), checkNotPast))
        }
        return errors
    }
}
