package com.eastwest.hospicecare.ui.appointments

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.AppointmentRepository
import com.eastwest.hospicecare.data.BookingResult
import com.eastwest.hospicecare.data.VisitRepository
import com.eastwest.hospicecare.data.VisitResult
import com.eastwest.hospicecare.data.VisitView
import com.eastwest.hospicecare.data.entity.AppointmentRow
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.Scope
import com.eastwest.hospicecare.domain.SessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock

data class AppointmentDetailUiState(
    val loading: Boolean = true,
    val accessDenied: Boolean = false,
    val appointment: AppointmentRow? = null,
    val visit: VisitView? = null,
    /** What the user is typing for the outcome before check-out. */
    val outcome: String = "",
    val message: String? = null,
    val busy: Boolean = false,
    val canEdit: Boolean = false,
    val canCancel: Boolean = false,
    val canCheckIn: Boolean = false,
    val canCheckOut: Boolean = false,
)

/**
 * One appointment: details, cancel (status change, US-11) and the visit
 * check-in / check-out with outcome notes (US-13).
 *
 * The `can…` flags only decide which buttons to show. Every action goes through
 * the repositories, which ask PolicyCheck with the appointment's patient and
 * assigned staff member.
 */
class AppointmentDetailViewModel(
    private val appointments: AppointmentRepository,
    private val visits: VisitRepository,
    private val appointmentId: String,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow(AppointmentDetailUiState())
    val state: StateFlow<AppointmentDetailUiState> = _state.asStateFlow()

    private fun scope(permission: Permission): Scope? =
        sessionManager.current.value?.let { policy.scopeFor(it.role, permission) }

    /** Called each time the screen is shown, so returning from Edit shows the change. */
    fun load() = viewModelScope.launch {
        try {
            val row = appointments.getAppointment(appointmentId)
            val visit = visits.getVisit(appointmentId)
            _state.update { it.copy(loading = false, appointment = row, visit = visit).withButtons() }
        } catch (e: AccessDeniedException) {
            denied()
        }
    }

    fun onOutcomeChange(value: String) = _state.update { it.copy(outcome = value, message = null) }

    fun cancel() = act {
        when (appointments.cancel(appointmentId)) {
            is BookingResult.Saved -> "Appointment cancelled"
            else -> "This appointment can no longer be cancelled"
        }
    }

    fun checkIn() = act { visits.checkIn(appointmentId).message("Checked in") }

    fun checkOut() = act {
        val result = visits.checkOut(appointmentId, _state.value.outcome)
        if (result == VisitResult.Done) _state.update { it.copy(outcome = "") }
        result.message("Checked out. Appointment completed.")
    }

    private fun VisitResult.message(done: String) = when (this) {
        VisitResult.Done -> done
        is VisitResult.Rejected -> message
    }

    /** Runs an action, shows its message, then reloads; a denial clears the screen. */
    private fun act(block: suspend () -> String) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                val message = block()
                val row = appointments.getAppointment(appointmentId)
                val visit = visits.getVisit(appointmentId)
                _state.update { it.copy(busy = false, message = message, appointment = row, visit = visit).withButtons() }
            } catch (e: AccessDeniedException) {
                denied()
            }
        }
    }

    // Nothing about the appointment stays on screen after a denial.
    private fun denied() {
        _state.value = AppointmentDetailUiState(loading = false, accessDenied = true)
    }

    /**
     * Role-aware buttons. For VISIT_RECORD with OWN scope (HCA), the button only
     * shows on the HCA's own appointments; the repository enforces the same rule.
     */
    private fun AppointmentDetailUiState.withButtons(): AppointmentDetailUiState {
        val row = appointment ?: return this
        val booked = row.status == AppointmentStatus.BOOKED
        val me = sessionManager.current.value?.staffId
        val record = when (scope(Permission.VISIT_RECORD)) {
            null -> false
            Scope.OWN -> row.staffId == me
            else -> true
        }
        return copy(
            canEdit = booked && visit == null && scope(Permission.APPOINTMENT_MANAGE) != null,
            canCancel = booked && visit == null && scope(Permission.APPOINTMENT_CANCEL) != null,
            canCheckIn = booked && visit == null && record,
            canCheckOut = booked && visit != null && visit.checkOut == null && record,
        )
    }
}
