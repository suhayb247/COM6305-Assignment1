package com.eastwest.hospicecare.ui.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eastwest.hospicecare.domain.AuthService
import com.eastwest.hospicecare.domain.LoginResult
import com.eastwest.hospicecare.domain.SessionManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Clock

data class LoginUiState(
    val username: String = "",
    val password: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    /** Neutral information, e.g. "Session timed out". Not an error, and names nobody. */
    val notice: String? = null,
    val loggedIn: Boolean = false,
) {
    val canSubmit: Boolean get() = username.isNotBlank() && password.isNotEmpty() && !busy

    /**
     * SR-10: never print the password. A data class's generated toString() lists every
     * field, so this state would reveal the typed password if it ever reached a log,
     * crash report or debugger dump (MobSF flagged its "password=" template in R4).
     * Only whether something was typed is shown.
     */
    override fun toString(): String {
        val shownPassword = if (password.isEmpty()) "<empty>" else "<redacted>"
        return "LoginUiState(username=$username, password=$shownPassword, busy=$busy, " +
            "error=$error, notice=$notice, loggedIn=$loggedIn)"
    }
}

/**
 * Login (US-01, US-02). The messages come straight from the acceptance criteria:
 * one generic message for an unknown username and a wrong password alike, so the
 * screen never reveals which usernames exist.
 */
class LoginViewModel(
    private val authService: AuthService,
    private val sessionManager: SessionManager,
    private val clock: Clock,
    // PBKDF2 takes a noticeable fraction of a second by design: run it on the CPU
    // pool so the UI stays responsive (NFR-02). Tests pass their own dispatcher.
    private val cpuDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    // US-07: after a timeout, the Login screen says why, once. The message says nothing
    // about who was logged in or what was on screen, since the next person may read it.
    private val _state = MutableStateFlow(
        LoginUiState(notice = if (sessionManager.consumeTimedOutNotice()) SESSION_TIMED_OUT else null),
    )
    val state: StateFlow<LoginUiState> = _state.asStateFlow()

    fun onUsernameChange(value: String) = _state.update { it.copy(username = value, error = null) }

    fun onPasswordChange(value: String) = _state.update { it.copy(password = value, error = null) }

    fun login() {
        val s = _state.value
        if (!s.canSubmit) return
        val password = s.password.toCharArray()
        // The password leaves UI state immediately, whatever the outcome; AuthService
        // wipes the CharArray copy. After a failure the user retypes it, as usual.
        _state.update { it.copy(password = "", busy = true, error = null) }

        viewModelScope.launch {
            val result = withContext(cpuDispatcher) { authService.login(s.username, password) }
            when (result) {
                is LoginResult.Success -> {
                    sessionManager.start(result.staff)
                    _state.update { LoginUiState(loggedIn = true) } // username cleared as well
                }
                LoginResult.InvalidCredentials ->
                    _state.update { it.copy(busy = false, error = INVALID_CREDENTIALS) }
                is LoginResult.Locked ->
                    _state.update { it.copy(busy = false, error = lockedMessage(result.until)) }
                LoginResult.Disabled ->
                    _state.update { it.copy(busy = false, error = DISABLED) }
            }
        }
    }

    /** Called once the screen has navigated away, so going back to login starts clean. */
    fun onNavigated() = _state.update { LoginUiState() }

    private fun lockedMessage(until: Long): String {
        // Round up, so "14 min 10 s" left reads as 15 minutes, never "0 minutes".
        val minutes = ((until - clock.millis()) + 59_999) / 60_000
        val unit = if (minutes == 1L) "minute" else "minutes"
        return "Too many failed attempts. This account is locked. Try again in $minutes $unit."
    }

    companion object {
        const val INVALID_CREDENTIALS = "Username or password incorrect"
        const val DISABLED = "This account has been disabled. Contact an administrator."
        const val SESSION_TIMED_OUT = "Session timed out. Please log in again."
    }
}
