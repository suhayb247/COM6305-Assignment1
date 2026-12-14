package com.eastwest.hospicecare.ui

import com.eastwest.hospicecare.ui.login.LoginUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SR-10 / R4 MobSF triage: a data class's generated toString() prints every field,
 * so LoginUiState would print the typed password if it ever reached a log, a crash
 * report or a debugger dump. Its toString() must redact the password.
 */
class LoginUiStateTest {

    private val password = "violet harbour lantern 42"

    @Test
    fun toString_doesNotContainThePassword() {
        val text = LoginUiState(username = "nurse.jones", password = password).toString()

        assertFalse(text.contains(password))
        assertTrue(text.contains("password=<redacted>"))
    }

    @Test
    fun toString_showsAnEmptyPasswordAsEmpty() {
        // Lets a developer tell "nothing typed yet" from "something typed" while debugging.
        val text = LoginUiState(username = "nurse.jones").toString()

        assertTrue(text.contains("password=<empty>"))
    }

    @Test
    fun toString_keepsTheNonSecretFields() {
        val text = LoginUiState(username = "nurse.jones", password = password, busy = true).toString()

        assertTrue(text.contains("username=nurse.jones"))
        assertTrue(text.contains("busy=true"))
    }
}
