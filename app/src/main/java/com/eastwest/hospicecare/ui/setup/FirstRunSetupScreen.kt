package com.eastwest.hospicecare.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.ui.common.LabeledTextField
import com.eastwest.hospicecare.ui.common.PasswordField
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

@Composable
fun FirstRunSetupScreen(viewModel: FirstRunSetupViewModel, onCompleted: () -> Unit) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state.completed) { if (state.completed) onCompleted() }
    FirstRunSetupContent(state = state, onChange = viewModel::onChange, onSubmit = viewModel::submit)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstRunSetupContent(
    state: SetupUiState,
    onChange: (SetupField, String) -> Unit,
    onSubmit: () -> Unit,
) {
    Scaffold(topBar = { TopAppBar(title = { Text("Set up HospiceCare") }) }) { padding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState()) // fields stay reachable at large font sizes
                .padding(16.dp),
        ) {
            Text(
                "Create the first administrator account",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "This screen appears only once, on a new installation. The administrator " +
                    "then creates all other staff accounts.",
                style = MaterialTheme.typography.bodyMedium,
            )
            LabeledTextField(
                label = "Username",
                value = state.value(SetupField.USERNAME),
                onValueChange = { onChange(SetupField.USERNAME, it) },
                error = state.visibleError(SetupField.USERNAME),
                hint = "For example j.smith",
                keyboardType = KeyboardType.Ascii,
            )
            LabeledTextField(
                label = "Full name",
                value = state.value(SetupField.DISPLAY_NAME),
                onValueChange = { onChange(SetupField.DISPLAY_NAME, it) },
                error = state.visibleError(SetupField.DISPLAY_NAME),
                capitalization = KeyboardCapitalization.Words,
            )
            LabeledTextField(
                label = "Work email",
                value = state.value(SetupField.EMAIL),
                onValueChange = { onChange(SetupField.EMAIL, it) },
                error = state.visibleError(SetupField.EMAIL),
                keyboardType = KeyboardType.Email,
            )
            PasswordField(
                label = "Password",
                value = state.value(SetupField.PASSWORD),
                onValueChange = { onChange(SetupField.PASSWORD, it) },
                error = state.visibleError(SetupField.PASSWORD),
                hint = "At least ${PasswordPolicy.MIN_LENGTH} characters. A phrase of several words works well.",
                imeAction = ImeAction.Next,
            )
            PasswordField(
                label = "Confirm password",
                value = state.value(SetupField.CONFIRM_PASSWORD),
                onValueChange = { onChange(SetupField.CONFIRM_PASSWORD, it) },
                error = state.visibleError(SetupField.CONFIRM_PASSWORD),
            )
            state.formError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    // TalkBack reads this out as soon as it appears.
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            PrimaryButton(
                text = "Create administrator",
                onClick = onSubmit,
                enabled = state.canSubmit,
                busy = state.busy,
            )
        }
    }
}

@Preview(showBackground = true, name = "Setup: errors shown")
@Composable
private fun FirstRunSetupPreview() {
    HospiceCareTheme {
        FirstRunSetupContent(
            state = SetupUiState(
                values = mapOf(
                    SetupField.USERNAME to "a.admin",
                    SetupField.DISPLAY_NAME to "Alex Example",
                    SetupField.EMAIL to "alex@example",
                    SetupField.PASSWORD to "short",
                    SetupField.CONFIRM_PASSWORD to "",
                ),
                touched = setOf(SetupField.EMAIL, SetupField.PASSWORD),
                errors = mapOf(
                    SetupField.EMAIL to "Enter a valid email address",
                    SetupField.PASSWORD to "Password must be at least 15 characters",
                    SetupField.CONFIRM_PASSWORD to "Passwords do not match",
                ),
            ),
            onChange = { _, _ -> },
            onSubmit = {},
        )
    }
}
