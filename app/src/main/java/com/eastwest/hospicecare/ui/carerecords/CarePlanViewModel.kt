package com.eastwest.hospicecare.ui.carerecords

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.CareRecordRepository
import com.eastwest.hospicecare.data.CareRecordResult
import com.eastwest.hospicecare.data.entity.CareRecordRow
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.CarePlanInput
import com.eastwest.hospicecare.domain.CareRecordRules
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PlaceOfCare
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock

data class CarePlanUiState(
    val loading: Boolean = true,
    val accessDenied: Boolean = false,
    /** The current version, or null if no plan has been written yet. */
    val current: CareRecordRow? = null,
    /** The current plan split back into its fields, for display. */
    val plan: CarePlanInput? = null,
    /** Clinician only (CARE_PLAN_WRITE): shows Edit / Create. */
    val canEdit: Boolean = false,
    val editing: Boolean = false,
    /** What the clinician is typing while [editing]. */
    val draft: CarePlanInput = CarePlanInput(goals = ""),
    val error: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
) {
    override fun toString(): String = "CarePlanUiState(editing=$editing)" // no clinical text in logs
}

/**
 * The care plan, including end-of-life preferences (US-16). Clinicians, Nurses
 * and HCAs on the team can read it; only Clinicians see Edit. Each save is a new
 * version (the earlier ones stay in the history), and saving from an out-of-date
 * copy is refused by the repository so nobody overwrites a colleague's change.
 */
class CarePlanViewModel(
    private val repository: CareRecordRepository,
    private val patientId: String,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    val clock: Clock,
) : ViewModel() {

    private val canEdit = sessionManager.current.value?.let { policy.scopeFor(it.role, Permission.CARE_PLAN_WRITE) } != null

    private val _state = MutableStateFlow(CarePlanUiState(canEdit = canEdit))
    val state: StateFlow<CarePlanUiState> = _state.asStateFlow()

    fun load() = viewModelScope.launch {
        try {
            val current = repository.getCarePlan(patientId)
            _state.update {
                it.copy(loading = false, current = current, plan = current?.let { row -> CareRecordRules.readCarePlan(row.content) })
            }
        } catch (e: AccessDeniedException) {
            denied()
        }
    }

    /** Starts editing from the current plan (or a blank one). */
    fun startEditing() = _state.update {
        it.copy(editing = true, draft = it.plan ?: CarePlanInput(goals = ""), error = null, message = null)
    }

    fun cancelEditing() = _state.update { it.copy(editing = false, error = null) }

    fun onGoals(value: String) = _state.update { it.copy(draft = it.draft.copy(goals = value), error = null) }
    fun onPlace(place: PlaceOfCare) = _state.update { it.copy(draft = it.draft.copy(preferredPlaceOfCare = place), error = null) }
    fun onWishes(value: String) = _state.update { it.copy(draft = it.draft.copy(endOfLifeWishes = value), error = null) }

    fun save() {
        val s = _state.value
        if (s.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                // basedOnId: the version this edit started from (null = first plan).
                when (val result = repository.saveCarePlan(patientId, s.draft, basedOnId = s.current?.id)) {
                    is CareRecordResult.Saved -> {
                        _state.update { it.copy(busy = false, editing = false, message = "Care plan saved as a new version") }
                        load()
                    }
                    is CareRecordResult.Rejected -> _state.update { it.copy(busy = false, error = result.message) }
                }
            } catch (e: AccessDeniedException) {
                denied()
            }
        }
    }

    private fun denied() {
        _state.value = CarePlanUiState(loading = false, accessDenied = true)
    }
}
