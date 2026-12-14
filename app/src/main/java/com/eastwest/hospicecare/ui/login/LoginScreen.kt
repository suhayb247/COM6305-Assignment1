package com.eastwest.hospicecare.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.security.IntegrityDecision
import com.eastwest.hospicecare.security.IntegrityIssue
import com.eastwest.hospicecare.ui.common.IntegrityWarningBanner
import com.eastwest.hospicecare.ui.common.LabeledTextField
import com.eastwest.hospicecare.ui.common.PasswordField
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

/**
 * @param integrity the device integrity result (SR-16); null while the checks are
 *   still running. A Warn shows the warning banner above the sign-in form.
 */
@Composable
fun LoginScreen(viewModel: LoginViewModel, integrity: IntegrityDecision?, onLoggedIn: () -> Unit) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state.loggedIn) {
        if (state.loggedIn) {
            onLoggedIn()
            viewModel.onNavigated()
        }
    }
    LoginContent(
        state = state,
        integrityIssues = (integrity as? IntegrityDecision.Warn)?.issues.orEmpty(),
        onUsernameChange = viewModel::onUsernameChange,
        onPasswordChange = viewModel::onPasswordChange,
        onSubmit = viewModel::login,
    )
}

/** Deliberately no "remember me" checkbox and no "show password" toggle (SR-04, shared devices). */
@Composable
fun LoginContent(
    state: LoginUiState,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSubmit: () -> Unit,
    integrityIssues: Set<IntegrityIssue> = emptySet(),
) {
    Scaffold { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        ) {
            Text(
                "HospiceCare",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text("Sign in with your work account", style = MaterialTheme.typography.bodyLarge)
            // SR-16: no close button; it stays while this screen is shown.
            if (integrityIssues.isNotEmpty()) IntegrityWarningBanner(integrityIssues)
            state.notice?.let {
                // Polite live region: TalkBack reads it out without interrupting.
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            LabeledTextField(
                label = "Username",
                value = state.username,
                onValueChange = onUsernameChange,
                keyboardType = KeyboardType.Ascii,
                enabled = !state.busy,
            )
            PasswordField(
                label = "Password",
                value = state.password,
                onValueChange = onPasswordChange,
                imeAction = ImeAction.Done,
            )
            state.error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            PrimaryButton(text = "Log in", onClick = onSubmit, enabled = state.canSubmit, busy = state.busy)
        }
    }
}

@Preview(showBackground = true, name = "Login: wrong password")
@Composable
private fun LoginErrorPreview() {
    HospiceCareTheme {
        LoginContent(
            state = LoginUiState(username = "j.smith", error = LoginViewModel.INVALID_CREDENTIALS),
            onUsernameChange = {}, onPasswordChange = {}, onSubmit = {},
        )
    }
}

@Preview(showBackground = true, name = "Login: device integrity warning")
@Composable
private fun LoginIntegrityWarningPreview() {
    HospiceCareTheme {
        LoginContent(
            state = LoginUiState(),
            onUsernameChange = {}, onPasswordChange = {}, onSubmit = {},
            integrityIssues = setOf(IntegrityIssue.DEBUGGER, IntegrityIssue.EMULATOR),
        )
    }
}

@Preview(showBackground = true, name = "Login: locked, 200% font", fontScale = 2f)
@Composable
private fun LoginLockedLargeFontPreview() {
    HospiceCareTheme {
        LoginContent(
            state = LoginUiState(
                username = "j.smith",
                error = "Too many failed attempts. This account is locked. Try again in 15 minutes.",
            ),
            onUsernameChange = {}, onPasswordChange = {}, onSubmit = {},
        )
    }
}
