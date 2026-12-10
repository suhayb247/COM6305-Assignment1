package com.eastwest.hospicecare.ui.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.StaffRepository
import com.eastwest.hospicecare.data.StatusChangeResult
import com.eastwest.hospicecare.data.entity.StaffSummary
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.SessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StaffListUiState(
    val loading: Boolean = true,
    val staff: List<StaffSummary> = emptyList(),
    val accessDenied: Boolean = false,
    /** The logged-in admin, whose own row has no Disable button (US-09). */
    val currentUserId: String? = null,
    val message: String? = null,
)

/** Admin's list of staff accounts (US-08, US-09). */
class StaffListViewModel(
    private val repository: StaffRepository,
    sessionManager: SessionManager,
) : ViewModel() {

    private val _state = MutableStateFlow(StaffListUiState(currentUserId = sessionManager.current.value?.staffId))
    val state: StateFlow<StaffListUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                repository.observeAll().collect { list -> _state.update { it.copy(loading = false, staff = list) } }
            } catch (e: AccessDeniedException) {
                // The repository refused (not an Admin): show the neutral message, no data.
                _state.update { it.copy(loading = false, accessDenied = true) }
            }
        }
    }

    /**
     * Disable a leaver, or re-enable an account (US-09). The list updates by itself
     * because it observes the table. Self-disable is refused by the repository;
     * the screen also hides the button on the Admin's own row.
     */
    fun setDisabled(staffId: String, disabled: Boolean) = viewModelScope.launch {
        val result = try {
            repository.setDisabled(staffId, disabled)
        } catch (e: AccessDeniedException) {
            _state.update { it.copy(accessDenied = true) }
            return@launch
        }
        val message = when (result) {
            StatusChangeResult.Done -> if (disabled) "Account disabled" else "Account enabled"
            StatusChangeResult.CannotDisableSelf -> "You cannot disable your own account"
            StatusChangeResult.NotFound -> "Account not found"
        }
        _state.update { it.copy(message = message) }
    }
}
