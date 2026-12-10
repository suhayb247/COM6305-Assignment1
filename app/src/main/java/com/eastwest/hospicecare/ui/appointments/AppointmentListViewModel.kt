package com.eastwest.hospicecare.ui.appointments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.AppointmentRepository
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.entity.AppointmentRow
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.Clock
import java.time.LocalDate

/** One row of the list, already formatted for display. */
data class AppointmentListItem(
    val id: String,
    val date: String,
    val time: String,
    val patientName: String,
    val staffName: String,
    val type: String,
    val location: String,
    val status: AppointmentStatus,
)

/**
 * The appointments list (US-11), filtered by day and by patient.
 * The repository decides which appointments this user may see (ALL, care team
 * or own); the filters only narrow that further.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppointmentListViewModel(
    private val appointments: AppointmentRepository,
    patients: PatientRepository,
    private val sessionManager: SessionManager,
    private val policy: PolicyCheck,
    private val clock: Clock,
    initialPatientId: String? = null,
) : ViewModel() {

    private fun can(permission: Permission): Boolean =
        sessionManager.current.value?.let { policy.scopeFor(it.role, permission) } != null

    /** Shows "Book appointment" (Receptionist, Clinician, Nurse). The repository still checks. */
    val canBook: Boolean get() = can(Permission.APPOINTMENT_MANAGE)

    private val _accessDenied = MutableStateFlow(false)
    val accessDenied: StateFlow<Boolean> = _accessDenied.asStateFlow()

    /** null = all dates. Starts on today, the most common question ("who am I seeing today?"). */
    private val _date = MutableStateFlow<LocalDate?>(if (initialPatientId == null) LocalDate.now(clock) else null)
    val date: StateFlow<LocalDate?> = _date.asStateFlow()

    /** null = all patients the user may see. */
    private val _patientId = MutableStateFlow(initialPatientId)
    val patientId: StateFlow<String?> = _patientId.asStateFlow()

    /** Patients for the filter: the same need-to-know list as the patient screen. */
    val patientChoices: StateFlow<List<Choice>> = patients.observeActivePatients()
        .map { list -> list.map { Choice(it.id, "${it.lastName}, ${it.firstName}") } }
        .catch { emit(emptyList()) } // a role that cannot list patients just has no patient filter
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val items: StateFlow<List<AppointmentListItem>> =
        combine(_date, _patientId) { d, p -> d to p }
            .flatMapLatest { (day, patient) ->
                val zone = clock.zone
                appointments.observeAppointments(
                    from = day?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(),
                    to = day?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli(),
                    patientId = patient,
                )
            }
            .map { rows -> rows.map { it.toItem() } }
            .catch { e ->
                if (e !is AccessDeniedException) throw e
                _accessDenied.value = true
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun previousDay() { _date.value = (_date.value ?: LocalDate.now(clock)).minusDays(1) }
    fun nextDay() { _date.value = (_date.value ?: LocalDate.now(clock)).plusDays(1) }
    fun today() { _date.value = LocalDate.now(clock) }
    fun allDates() { _date.value = null }
    fun onPatientFilter(id: String?) { _patientId.value = id }

    private fun AppointmentRow.toItem() = AppointmentListItem(
        id = id,
        date = formatDate(startTime, clock.zone),
        time = "${formatTime(startTime, clock.zone)}–${formatTime(endTime, clock.zone)}",
        patientName = "$patientLastName, $patientFirstName",
        staffName = staffName,
        type = type.label(),
        location = location,
        status = status,
    )
}
