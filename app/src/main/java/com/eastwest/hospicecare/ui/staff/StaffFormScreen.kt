package com.eastwest.hospicecare.ui.staff

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.domain.PasswordPolicy
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.LabeledTextField
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.common.PasswordField
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.common.label
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

@Composable
fun StaffFormScreen(viewModel: StaffFormViewModel, onBack: () -> Unit, onCreated: () -> Unit) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state.created) { if (state.created) onCreated() }
    StaffFormContent(
        state = state,
        onBack = onBack,
        onChange = viewModel::onChange,
        onRoleChange = viewModel::onRoleChange,
        onSubmit = viewModel::submit,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffFormContent(
    state: StaffFormUiState,
    onBack: () -> Unit,
    onChange: (StaffField, String) -> Unit,
    onRoleChange: (Role) -> Unit,
    onSubmit: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add staff account") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        if (state.accessDenied) {
            AccessDeniedMessage(Modifier.padding(padding))
            return@Scaffold
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            LabeledTextField(
                label = "Username",
                value = state.value(StaffField.USERNAME),
                onValueChange = { onChange(StaffField.USERNAME, it) },
                error = state.visibleError(StaffField.USERNAME),
                hint = "For example j.smith. Must be unique.",
                keyboardType = KeyboardType.Ascii,
            )
            LabeledTextField(
                label = "Full name",
                value = state.value(StaffField.DISPLAY_NAME),
                onValueChange = { onChange(StaffField.DISPLAY_NAME, it) },
                error = state.visibleError(StaffField.DISPLAY_NAME),
                capitalization = KeyboardCapitalization.Words,
            )
            LabeledTextField(
                label = "Work email",
                value = state.value(StaffField.EMAIL),
                onValueChange = { onChange(StaffField.EMAIL, it) },
                error = state.visibleError(StaffField.EMAIL),
                keyboardType = KeyboardType.Email,
            )

            Text("Role", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Column(Modifier.selectableGroup()) { // TalkBack reads the roles as one group
                Role.entries.forEach { role ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MinTouchTarget)
                            .selectable(
                                selected = state.role == role,
                                role = androidx.compose.ui.semantics.Role.RadioButton,
                            ) { onRoleChange(role) },
                    ) {
                        RadioButton(selected = state.role == role, onClick = null) // the row handles clicks
                        Text(role.label(), Modifier.padding(start = 8.dp))
                    }
                }
            }

            PasswordField(
                label = "Initial password",
                value = state.value(StaffField.PASSWORD),
                onValueChange = { onChange(StaffField.PASSWORD, it) },
                error = state.visibleError(StaffField.PASSWORD),
                hint = "At least ${PasswordPolicy.MIN_LENGTH} characters. Give it to the person in private.",
                imeAction = ImeAction.Next,
            )
            PasswordField(
                label = "Confirm password",
                value = state.value(StaffField.CONFIRM_PASSWORD),
                onValueChange = { onChange(StaffField.CONFIRM_PASSWORD, it) },
                error = state.visibleError(StaffField.CONFIRM_PASSWORD),
            )
            state.formError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            PrimaryButton(text = "Create account", onClick = onSubmit, enabled = state.canSubmit, busy = state.busy)
        }
    }
}

@Preview(showBackground = true, name = "Add staff")
@Composable
private fun StaffFormPreview() {
    HospiceCareTheme {
        StaffFormContent(
            state = StaffFormUiState(
                values = StaffField.entries.associateWith { "" } + (StaffField.USERNAME to "n.sample"),
                role = Role.NURSE,
                takenErrors = mapOf(StaffField.USERNAME to "This username is already in use"),
            ),
            onBack = {}, onChange = { _, _ -> }, onRoleChange = {}, onSubmit = {},
        )
    }
}
