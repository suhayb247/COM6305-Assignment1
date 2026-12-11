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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Clock

data class CareRecordHistoryUiState(
    val loading: Boolean = true,
    val accessDenied: Boolean = false,
    /** Newest first: the current version on top, then the earlier ones. */
    val versions: List<CareRecordRow> = emptyList(),
    /** Show "Amend": a symptom or note, and the role has CARE_NOTE_WRITE. */
    val canAmend: Boolean = false,
) {
    val current: CareRecordRow? get() = versions.firstOrNull()
}

/**
 * Every version of one record, with author and time (US-15: "earlier versions
 * remain viewable"). Amend always works on the current (latest) version.
 */
class CareRecordHistoryViewModel(
    private val repository: CareRecordRepository,
    private val recordId: String,
    private val policy: PolicyCheck,
    private val sessionManager: SessionManager,
    val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow(CareRecordHistoryUiState())
    val state: StateFlow<CareRecordHistoryUiState> = _state.asStateFlow()

    /** Called each time the screen is shown, so a new version appears after amending. */
    fun load() = viewModelScope.launch {
        try {
            val newestFirst = repository.history(recordId).reversed()
            val type = newestFirst.firstOrNull()?.type
            val mayWriteNotes = sessionManager.current.value
                ?.let { policy.scopeFor(it.role, Permission.CARE_NOTE_WRITE) } != null
            _state.value = CareRecordHistoryUiState(
                loading = false,
                versions = newestFirst,
                canAmend = mayWriteNotes && (type == CareRecordType.SYMPTOM || type == CareRecordType.NOTE),
            )
        } catch (e: AccessDeniedException) {
            _state.value = CareRecordHistoryUiState(loading = false, accessDenied = true)
        }
    }
}
