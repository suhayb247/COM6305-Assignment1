package com.eastwest.hospicecare.ui.patients

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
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
)

/** View one patient and archive them (US-05). There is no delete, here or anywhere. */
class PatientDetailViewModel(
    private val repository: PatientRepository,
    private val patientId: String,
) : ViewModel() {

    private val _state = MutableStateFlow(PatientDetailUiState())
    val state: StateFlow<PatientDetailUiState> = _state.asStateFlow()

    /**
     * Called each time the screen is shown, not just once, so returning from the
     * edit form shows the saved changes.
     */
    fun load() = viewModelScope.launch {
        val patient = repository.getPatient(patientId)
        val kin = if (patient != null) repository.getNextOfKin(patientId) else emptyList()
        _state.update { it.copy(loading = false, patient = patient, nextOfKin = kin) }
    }

    /** [status] is DISCHARGED or DECEASED. The record is kept; it just leaves the active list. */
    fun archive(status: PatientStatus) = viewModelScope.launch {
        repository.archive(patientId, status)
        _state.update { it.copy(archived = true) }
    }
}
