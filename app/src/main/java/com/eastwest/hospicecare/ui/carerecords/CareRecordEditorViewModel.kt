package com.eastwest.hospicecare.ui.carerecords

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.CareRecordRepository
import com.eastwest.hospicecare.data.CareRecordResult
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.ObservationInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CareRecordEditorUiState(
    val loading: Boolean = false,
    val accessDenied: Boolean = false,
    val type: CareRecordType = CareRecordType.NOTE,
    /** True when this saves a new version of an existing record (US-15). */
    val amending: Boolean = false,
    /** Symptom or note text. */
    val text: String = "",
    // Observation fields (US-14). painAssessed false = store no pain score this time.
    val painAssessed: Boolean = true,
    val painScore: Int = 0,
    val breathing: String = "",
    val nutrition: String = "",
    val otherNotes: String = "",
    /** From the repository's validation; never contains the text typed. */
    val error: String? = null,
    val busy: Boolean = false,
    val saved: Boolean = false,
) {
    override fun toString(): String = "CareRecordEditorUiState(type=$type, amending=$amending)" // no clinical text in logs
}

/**
 * Add an observation, symptom or note (US-14), or amend a symptom or note (US-15).
 *
 * Give either [newType] (a new record) or [amendId] (the latest version to amend;
 * its text is loaded so the user edits it rather than retyping). The rules and
 * the RBAC check are in CareRecordRepository; this class only holds what is typed.
 */
class CareRecordEditorViewModel(
    private val repository: CareRecordRepository,
    private val patientId: String,
    newType: CareRecordType?,
    private val amendId: String?,
) : ViewModel() {

    private val _state = MutableStateFlow(
        CareRecordEditorUiState(type = newType ?: CareRecordType.NOTE, amending = amendId != null, loading = amendId != null),
    )
    val state: StateFlow<CareRecordEditorUiState> = _state.asStateFlow()

    init {
        require((newType == null) != (amendId == null)) { "give a new type or a record to amend, not both" }
        if (amendId != null) loadForAmend(amendId)
    }

    private fun loadForAmend(id: String) = viewModelScope.launch {
        try {
            val row = repository.getRecord(id)
            _state.update { it.copy(loading = false, type = row?.type ?: it.type, text = row?.content.orEmpty()) }
        } catch (e: AccessDeniedException) {
            denied()
        }
    }

    fun onText(value: String) = _state.update { it.copy(text = value, error = null) }
    fun onPainAssessed(value: Boolean) = _state.update { it.copy(painAssessed = value, error = null) }

    /** The slider gives a Float; it snaps to whole numbers, and this keeps it in 0..10. */
    fun onPainScore(value: Float) = _state.update { it.copy(painScore = value.toInt().coerceIn(0, 10), error = null) }
    fun onBreathing(value: String) = _state.update { it.copy(breathing = value, error = null) }
    fun onNutrition(value: String) = _state.update { it.copy(nutrition = value, error = null) }
    fun onOtherNotes(value: String) = _state.update { it.copy(otherNotes = value, error = null) }

    fun save() {
        val s = _state.value
        if (s.busy) return // a double tap must not save two records
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                val result = when {
                    amendId != null -> repository.amendEntry(amendId, s.text)
                    s.type == CareRecordType.OBSERVATION -> repository.addObservation(
                        patientId,
                        ObservationInput(if (s.painAssessed) s.painScore else null, s.breathing, s.nutrition, s.otherNotes),
                    )
                    else -> repository.addEntry(patientId, s.type, s.text)
                }
                _state.update {
                    when (result) {
                        is CareRecordResult.Saved -> it.copy(busy = false, saved = true)
                        is CareRecordResult.Rejected -> it.copy(busy = false, error = result.message)
                    }
                }
            } catch (e: AccessDeniedException) {
                denied()
            }
        }
    }

    private fun denied() {
        _state.value = CareRecordEditorUiState(accessDenied = true)
    }
}
