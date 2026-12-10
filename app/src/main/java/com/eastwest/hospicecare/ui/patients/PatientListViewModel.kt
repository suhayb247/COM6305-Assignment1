package com.eastwest.hospicecare.ui.patients

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.data.PatientRepository
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.domain.AccessDeniedException
import com.eastwest.hospicecare.domain.Permission
import com.eastwest.hospicecare.domain.PolicyCheck
import com.eastwest.hospicecare.domain.SessionManager
import com.eastwest.hospicecare.ui.common.formatEpochDay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** One row of the list: only what the list shows, already formatted. */
data class PatientListItem(
    val id: String,
    val name: String,
    val hospiceNumber: String,
    val dateOfBirth: String,
)

class PatientListViewModel(
    repository: PatientRepository,
    private val sessionManager: SessionManager,
    private val policy: PolicyCheck,
) : ViewModel() {

    /**
     * Role-aware navigation: hide what this role cannot do. This is convenience
     * only; the repositories still check every call (US-10).
     */
    private fun can(permission: Permission): Boolean =
        sessionManager.current.value?.let { policy.scopeFor(it.role, permission) } != null

    /** Admin only: shows the "Staff" button (US-08). */
    val canManageStaff: Boolean get() = can(Permission.STAFF_MANAGE)

    /** Admin only: shows the "Audit" button (US-18). */
    val canReadAudit: Boolean get() = can(Permission.AUDIT_READ)

    /** Receptionist only: shows "Register patient" (matrix: only they can create). */
    val canRegister: Boolean get() = can(Permission.PATIENT_CREATE)

    private val _accessDenied = MutableStateFlow(false)
    /** True if the repository refused to list patients at all. */
    val accessDenied: StateFlow<Boolean> = _accessDenied.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Name of the logged-in user, for the top bar. */
    val userName: StateFlow<String> = sessionManager.current
        .map { it?.displayName.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    /**
     * Active patients, filtered by the search box. The repository returns a Flow,
     * so this list updates by itself when a patient is registered or archived.
     * Searching happens in memory over the already-loaded list: no user text is
     * ever placed into SQL.
     *
     * WhileSubscribed(5_000): stop listening to the database 5 s after the screen
     * goes away, but survive a quick rotation without reloading.
     */
    val patients: StateFlow<List<PatientListItem>> =
        combine(repository.observeActivePatients(), _query) { list, q -> list.filter { it.matches(q) } }
            .map { list -> list.map { it.toListItem() } }
            // A denial becomes the "no access" message instead of crashing the app.
            .catch { e ->
                if (e !is AccessDeniedException) throw e
                _accessDenied.value = true
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onQueryChange(value: String) {
        _query.value = value
    }

    /** Logout: ending the session makes navigation clear the back stack (see AppNavHost). Audited. */
    fun logout() = sessionManager.logout()

    private fun Patient.matches(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return "$firstName $lastName".contains(q, ignoreCase = true) ||
            "$lastName $firstName".contains(q, ignoreCase = true)
    }

    private fun Patient.toListItem() = PatientListItem(
        id = id,
        name = "$lastName, $firstName",
        hospiceNumber = hospiceNumber,
        dateOfBirth = formatEpochDay(dateOfBirth),
    )
}
