package com.eastwest.hospicecare.ui.patients

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.entity.CareTeamMember
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.Scope
import com.eastwest.hospicecare.domain.SessionManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PatientDetailUiState(
    val loading: Boolean = true,
    val patient: Patient? = null,
    val nextOfKin: List<NextOfKin> = emptyList(),
    val archived: Boolean = false,
    /** The repository said no: show the neutral message and no patient data (US-10). */
    val accessDenied: Boolean = false,
    val careTeam: List<CareTeamMember> = emptyList(),
    /** Staff who could be added; filled when the "Add" dialog opens. */
    val assignable: List<CareTeamMember> = emptyList(),
    val canManageCareTeam: Boolean = false,
    val canEdit: Boolean = false,
    val canArchive: Boolean = false,
    /** Show the "Care records" section (US-14). Never true for Receptionist or Admin. */
    val canReadCareRecords: Boolean = false,
    val canReadCarePlan: Boolean = false,
)

/**
 * View one patient, archive them (US-05) and manage their care team (US-04).
 * There is no delete, here or anywhere.
 *
 * Every call goes through PatientRepository, which checks PolicyCheck. The
 * `can…` flags below only decide which buttons to SHOW.
 */
class PatientDetailViewModel(
    private val repository: PatientRepository,
    private val patientId: String,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
) : ViewModel() {

    private val _state = MutableStateFlow(permissionFlags())
    val state: StateFlow<PatientDetailUiState> = _state.asStateFlow()

    private var careTeamJob: Job? = null

    private fun can(permission: Permission): Boolean =
        sessionManager.current.value?.let { policy.scopeFor(it.role, permission) } != null

    // Which buttons to show for this role (role-aware UI; the repository still decides).
    private fun permissionFlags() = PatientDetailUiState(
        canManageCareTeam = can(Permission.CARE_TEAM_MANAGE),
        canEdit = can(Permission.PATIENT_UPDATE),
        canArchive = can(Permission.PATIENT_ARCHIVE),
        canReadCareRecords = can(Permission.CARE_RECORD_READ),
        canReadCarePlan = can(Permission.CARE_PLAN_READ),
    )

    /**
     * Called each time the screen is shown, not just once, so returning from the
     * edit form shows the saved changes.
     */
    fun load() = viewModelScope.launch {
        try {
            val patient = repository.getPatient(patientId)
            val kin = if (patient != null) repository.getNextOfKin(patientId) else emptyList()
            _state.update { it.copy(loading = false, patient = patient, nextOfKin = kin) }
            if (patient != null && careTeamJob == null) observeCareTeam()
        } catch (e: AccessDeniedException) {
            denied()
        }
    }

    private fun observeCareTeam() {
        careTeamJob = viewModelScope.launch {
            try {
                repository.observeCareTeam(patientId).collect { team -> _state.update { it.copy(careTeam = team) } }
            } catch (e: AccessDeniedException) {
                denied()
            }
        }
    }

    /** [status] is DISCHARGED or DECEASED. The record is kept; it just leaves the active list. */
    fun archive(status: PatientStatus) = viewModelScope.launch {
        try {
            repository.archive(patientId, status)
            _state.update { it.copy(archived = true) }
        } catch (e: AccessDeniedException) {
            denied()
        }
    }

    /** Loads who can be added, leaving out people already on the team. */
    fun loadAssignable() = viewModelScope.launch {
        try {
            val onTeam = _state.value.careTeam.map { it.staffId }.toSet()
            val candidates = repository.assignableStaff(patientId).filter { it.staffId !in onTeam }
            _state.update { it.copy(assignable = candidates) }
        } catch (e: AccessDeniedException) {
            denied()
        }
    }

    fun addToCareTeam(staffId: String) = viewModelScope.launch {
        try {
            repository.addToCareTeam(patientId, staffId)
        } catch (e: AccessDeniedException) {
            denied()
        }
    }

    fun removeFromCareTeam(staffId: String) = viewModelScope.launch {
        try {
            repository.removeFromCareTeam(patientId, staffId)
            // A Clinician who removes themselves has lost need-to-know for this
            // patient, so stop showing the record straight away.
            val me = sessionManager.current.value
            if (me != null && me.staffId == staffId &&
                policy.scopeFor(me.role, Permission.PATIENT_READ) == Scope.CARE_TEAM
            ) {
                denied()
            }
        } catch (e: AccessDeniedException) {
            denied()
        }
    }

    // Clear every piece of patient data, not just hide it.
    private fun denied() {
        careTeamJob?.cancel()
        _state.value = PatientDetailUiState(loading = false, accessDenied = true)
    }
}
