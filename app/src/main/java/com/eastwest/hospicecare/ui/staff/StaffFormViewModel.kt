package com.eastwest.hospicecare.ui.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.CreateStaffResult
import com.eastwest.hospicecare.data.StaffRepository
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.domain.Validators
import com.eastwest.hospicecare.ui.common.errorOrNull
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class StaffField { USERNAME, DISPLAY_NAME, EMAIL, PASSWORD, CONFIRM_PASSWORD }

data class StaffFormUiState(
    val values: Map<StaffField, String> = StaffField.entries.associateWith { "" },
    val role: Role? = null, // no default: the Admin must choose a role on purpose
    val touched: Set<StaffField> = emptySet(),
    val errors: Map<StaffField, String> = emptyMap(),
    /** Errors only the database can find (username or email already used). */
    val takenErrors: Map<StaffField, String> = emptyMap(),
    val busy: Boolean = false,
    val formError: String? = null,
    val accessDenied: Boolean = false,
    val created: Boolean = false,
) {
    fun value(field: StaffField) = values.getValue(field)
    fun visibleError(field: StaffField) = takenErrors[field] ?: if (field in touched) errors[field] else null
    val canSubmit: Boolean get() = errors.isEmpty() && takenErrors.isEmpty() && role != null && !busy
}

/**
 * Create a staff account (US-08). Same validation as first-run setup, plus a role.
 * The checks here only drive the form; StaffRepository repeats them and makes the
 * final decision, including the STAFF_MANAGE permission check.
 */
class StaffFormViewModel(
    private val repository: StaffRepository,
    private val policy: PasswordPolicy,
    // PBKDF2 is slow CPU work: keep it off the main thread. Tests pass their own dispatcher.
    private val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _state = MutableStateFlow(StaffFormUiState().let { it.copy(errors = validate(it.values)) })
    val state: StateFlow<StaffFormUiState> = _state.asStateFlow()

    fun onChange(field: StaffField, value: String) {
        _state.update {
            val values = it.values + (field to value)
            it.copy(
                values = values,
                touched = it.touched + field,
                errors = validate(values),
                takenErrors = it.takenErrors - field, // retyping clears "already in use"
                formError = null,
            )
        }
    }

    fun onRoleChange(role: Role) = _state.update { it.copy(role = role) }

    fun submit() {
        val s = _state.value
        val role = s.role ?: return
        if (!s.canSubmit) return
        val password = s.value(StaffField.PASSWORD).toCharArray()
        // Clear the password from UI state at once; the CharArray is wiped by the repository.
        _state.update {
            it.copy(
                busy = true,
                values = it.values + (StaffField.PASSWORD to "") + (StaffField.CONFIRM_PASSWORD to ""),
                touched = it.touched - StaffField.PASSWORD - StaffField.CONFIRM_PASSWORD,
            )
        }
        viewModelScope.launch {
            val result = try {
                withContext(cpuDispatcher) {
                    repository.create(
                        username = s.value(StaffField.USERNAME),
                        email = s.value(StaffField.EMAIL),
                        displayName = s.value(StaffField.DISPLAY_NAME),
                        role = role,
                        password = password,
                    )
                }
            } catch (e: AccessDeniedException) {
                null
            }
            _state.update {
                val cleared = it.copy(busy = false, errors = validate(it.values))
                when (result) {
                    null -> cleared.copy(accessDenied = true)
                    is CreateStaffResult.Created -> cleared.copy(created = true)
                    CreateStaffResult.DuplicateUsername ->
                        cleared.copy(takenErrors = mapOf(StaffField.USERNAME to "This username is already in use"))
                    CreateStaffResult.DuplicateEmail ->
                        cleared.copy(takenErrors = mapOf(StaffField.EMAIL to "This email is already in use"))
                    is CreateStaffResult.Rejected -> cleared.copy(formError = result.message)
                }
            }
        }
    }

    private fun validate(values: Map<StaffField, String>): Map<StaffField, String> {
        val password = values.getValue(StaffField.PASSWORD)
        val passwordChars = password.toCharArray()
        val policyError = policy.check(passwordChars).errorOrNull()
        passwordChars.fill('\u0000')
        return buildMap {
            Validators.validateUsername(values.getValue(StaffField.USERNAME).trim()).errorOrNull()
                ?.let { put(StaffField.USERNAME, it) }
            Validators.validateName(values.getValue(StaffField.DISPLAY_NAME).trim()).errorOrNull()
                ?.let { put(StaffField.DISPLAY_NAME, it) }
            Validators.validateEmail(values.getValue(StaffField.EMAIL).trim()).errorOrNull()
                ?.let { put(StaffField.EMAIL, it) }
            policyError?.let { put(StaffField.PASSWORD, it) }
            if (values.getValue(StaffField.CONFIRM_PASSWORD) != password) {
                put(StaffField.CONFIRM_PASSWORD, "Passwords do not match")
            }
        }
    }
}
