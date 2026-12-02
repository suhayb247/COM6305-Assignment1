package com.eastwest.hospicecare.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.BootstrapResult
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

enum class SetupField { USERNAME, DISPLAY_NAME, EMAIL, PASSWORD, CONFIRM_PASSWORD }

data class SetupUiState(
    val values: Map<SetupField, String> = SetupField.entries.associateWith { "" },
    /** Fields the user has typed in. Errors only show for these, not on an empty new form. */
    val touched: Set<SetupField> = emptySet(),
    val errors: Map<SetupField, String> = emptyMap(),
    val busy: Boolean = false,
    val formError: String? = null,
    val completed: Boolean = false,
) {
    fun value(field: SetupField) = values.getValue(field)
    fun visibleError(field: SetupField) = if (field in touched) errors[field] else null
    val canSubmit: Boolean get() = errors.isEmpty() && !busy
}

/**
 * First-run setup: creates the first Administrator (bootstrap). AuthService refuses
 * this once any staff exist, so the screen cannot be used to add a second admin.
 */
class FirstRunSetupViewModel(
    private val authService: AuthService,
    private val policy: PasswordPolicy,
    // PBKDF2 is deliberately slow CPU work, so it runs on the Default (CPU) pool,
    // never the main thread, or the UI would freeze. Tests pass their own dispatcher.
    private val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private val _state = MutableStateFlow(SetupUiState().let { it.copy(errors = validate(it.values)) })
    val state: StateFlow<SetupUiState> = _state.asStateFlow()

    fun onChange(field: SetupField, value: String) {
        _state.update {
            val values = it.values + (field to value)
            it.copy(values = values, touched = it.touched + field, errors = validate(values), formError = null)
        }
    }

    fun submit() {
        val s = _state.value
        if (!s.canSubmit) return
        val password = s.value(SetupField.PASSWORD).toCharArray()
        // Remove the password from UI state straight away; the CharArray copy is
        // wiped by AuthService after hashing.
        _state.update {
            it.copy(
                busy = true,
                values = it.values + (SetupField.PASSWORD to "") + (SetupField.CONFIRM_PASSWORD to ""),
                touched = it.touched - SetupField.PASSWORD - SetupField.CONFIRM_PASSWORD,
            )
        }
        viewModelScope.launch {
            val result = withContext(cpuDispatcher) {
                authService.createInitialAdmin(
                    username = s.value(SetupField.USERNAME),
                    email = s.value(SetupField.EMAIL),
                    displayName = s.value(SetupField.DISPLAY_NAME),
                    password = password,
                )
            }
            _state.update {
                val cleared = it.copy(busy = false, errors = validate(it.values))
                when (result) {
                    is BootstrapResult.Created, BootstrapResult.AlreadyInitialised -> cleared.copy(completed = true)
                    is BootstrapResult.Rejected -> cleared.copy(formError = result.message)
                }
            }
        }
    }

    private fun validate(values: Map<SetupField, String>): Map<SetupField, String> {
        val password = values.getValue(SetupField.PASSWORD)
        val passwordChars = password.toCharArray()
        val policyError = policy.check(passwordChars).errorOrNull()
        passwordChars.fill('\u0000')
        return buildMap {
            Validators.validateUsername(values.getValue(SetupField.USERNAME).trim()).errorOrNull()
                ?.let { put(SetupField.USERNAME, it) }
            Validators.validateName(values.getValue(SetupField.DISPLAY_NAME).trim()).errorOrNull()
                ?.let { put(SetupField.DISPLAY_NAME, it) }
            Validators.validateEmail(values.getValue(SetupField.EMAIL).trim()).errorOrNull()
                ?.let { put(SetupField.EMAIL, it) }
            policyError?.let { put(SetupField.PASSWORD, it) }
            if (values.getValue(SetupField.CONFIRM_PASSWORD) != password) {
                put(SetupField.CONFIRM_PASSWORD, "Passwords do not match")
            }
        }
    }
}
