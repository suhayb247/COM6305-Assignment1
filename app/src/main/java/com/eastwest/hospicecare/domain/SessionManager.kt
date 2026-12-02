package com.eastwest.hospicecare.domain

import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.Staff
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The logged-in user. Deliberately holds only what screens and (from R2)
 * PolicyCheck need: no password hash, salt or email.
 */
data class Session(val staffId: String, val displayName: String, val role: Role)

/**
 * Who is logged in right now (US-01; US-07 adds the inactivity timeout in R2).
 *
 * Memory only, by design (05-architecture: "no tokens persisted"). Nothing is
 * written to disk, so there is no session file to steal, and closing or killing
 * the app always means logging in again. There is no "remember me".
 *
 * Screens observe [current]. When it becomes null (logout), the navigation code
 * clears the back stack and returns to the login screen.
 */
class SessionManager {

    private val _current = MutableStateFlow<Session?>(null)
    val current: StateFlow<Session?> = _current.asStateFlow()

    fun start(staff: Staff) {
        _current.value = Session(staff.id, staff.displayName, staff.role)
    }

    fun end() {
        _current.value = null
    }
}
