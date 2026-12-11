package com.eastwest.hospicecare.ui.carerecords

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.CareRecordRepository
import com.eastwest.hospicecare.data.entity.CareRecordRow
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock

data class CareRecordsUiState(
    val loading: Boolean = true,
    val accessDenied: Boolean = false,
    /** Latest version of each record, newest first. */
    val records: List<CareRecordRow> = emptyList(),
    /** null = all types. */
    val filter: CareRecordType? = null,
    val canAddObservation: Boolean = false,
    val canAddNote: Boolean = false,
    val canOpenCarePlan: Boolean = false,
)

/**
 * The care record timeline for one patient (US-14), with a type filter.
 * The list updates by itself when a record is added (it is a Flow from Room).
 *
 * The `can…` flags only decide which buttons to SHOW; CareRecordRepository
 * checks PolicyCheck on every call, including the timeline itself.
 */
class CareRecordsViewModel(
    private val repository: CareRecordRepository,
    private val patientId: String,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    val clock: Clock,
) : ViewModel() {

    private fun can(permission: Permission): Boolean =
        sessionManager.current.value?.let { policy.scopeFor(it.role, permission) } != null

    private val _state = MutableStateFlow(
        CareRecordsUiState(
            canAddObservation = can(Permission.OBSERVATION_CREATE),
            canAddNote = can(Permission.CARE_NOTE_WRITE),
            canOpenCarePlan = can(Permission.CARE_PLAN_READ),
        ),
    )
    val state: StateFlow<CareRecordsUiState> = _state.asStateFlow()

    private var timelineJob: Job? = null

    init {
        observe(null)
    }

    /** Shows only [type] (null = all). Restarts the query with the new filter. */
    fun setFilter(type: CareRecordType?) {
        if (type == _state.value.filter) return
        _state.update { it.copy(filter = type) }
        observe(type)
    }

    private fun observe(type: CareRecordType?) {
        timelineJob?.cancel()
        timelineJob = viewModelScope.launch {
            try {
                repository.observeTimeline(patientId, type).collect { rows ->
                    _state.update { it.copy(loading = false, records = rows) }
                }
            } catch (e: AccessDeniedException) {
                // Clear everything, not just hide it.
                _state.value = CareRecordsUiState(loading = false, accessDenied = true)
            }
        }
    }
}
