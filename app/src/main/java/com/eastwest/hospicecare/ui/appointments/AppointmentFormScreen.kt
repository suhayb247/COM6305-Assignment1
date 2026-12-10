package com.eastwest.hospicecare.ui.appointments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.AppointmentType
import com.eastwest.hospicecare.domain.AppointmentField
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.LabeledTextField
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

@Composable
fun AppointmentFormScreen(
    viewModel: AppointmentFormViewModel,
    onBack: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state.savedId) { state.savedId?.let(onSaved) }
    AppointmentFormContent(state, onBack, viewModel::onChange, viewModel::save)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppointmentFormContent(
    state: AppointmentFormUiState,
    onBack: () -> Unit,
    onChange: (AppointmentField, String) -> Unit,
    onSave: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.isEdit) "Edit appointment" else "Book appointment") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.accessDenied -> AccessDeniedMessage(Modifier.padding(padding))
            state.loading -> CircularProgressIndicator(Modifier.padding(padding).padding(24.dp))
            else -> Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                ChoiceField(
                    label = "Patient",
                    selectedId = state.value(AppointmentField.PATIENT).ifEmpty { null },
                    choices = state.patients,
                    onSelect = { onChange(AppointmentField.PATIENT, it) },
                    error = state.visibleError(AppointmentField.PATIENT),
                )
                ChoiceField(
                    label = "Staff member",
                    selectedId = state.value(AppointmentField.STAFF).ifEmpty { null },
                    choices = state.staff,
                    onSelect = { onChange(AppointmentField.STAFF, it) },
                    error = state.visibleError(AppointmentField.STAFF),
                )
                LabeledTextField(
                    label = "Date (DD/MM/YYYY)",
                    value = state.value(AppointmentField.DATE),
                    onValueChange = { onChange(AppointmentField.DATE, it) },
                    error = state.visibleError(AppointmentField.DATE),
                    keyboardType = KeyboardType.Number,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LabeledTextField(
                        label = "Start (HH:MM)",
                        value = state.value(AppointmentField.START),
                        onValueChange = { onChange(AppointmentField.START, it) },
                        error = state.visibleError(AppointmentField.START),
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                    LabeledTextField(
                        label = "End (HH:MM)",
                        value = state.value(AppointmentField.END),
                        onValueChange = { onChange(AppointmentField.END, it) },
                        error = state.visibleError(AppointmentField.END),
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                    )
                }

                Text("Type", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                Column(Modifier.selectableGroup()) { // TalkBack reads the types as one group
                    AppointmentType.entries.forEach { type ->
                        val selected = state.value(AppointmentField.TYPE) == type.name
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = MinTouchTarget)
                                .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.RadioButton) {
                                    onChange(AppointmentField.TYPE, type.name)
                                },
                        ) {
                            RadioButton(selected = selected, onClick = null) // the row handles clicks
                            Text(type.label(), Modifier.padding(start = 8.dp))
                        }
                    }
                    state.visibleError(AppointmentField.TYPE)?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }

                LabeledTextField(
                    label = "Location",
                    value = state.value(AppointmentField.LOCATION),
                    onValueChange = { onChange(AppointmentField.LOCATION, it) },
                    error = state.visibleError(AppointmentField.LOCATION),
                    hint = "For example: Patient's home",
                    capitalization = KeyboardCapitalization.Sentences,
                )

                if (state.clashes.isNotEmpty()) ClashCard(state.clashes)
                state.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }

                PrimaryButton(
                    text = if (state.isEdit) "Save changes" else "Book appointment",
                    onClick = onSave,
                    busy = state.saving,
                )
            }
        }
    }
}

/** US-12: the booking is blocked and the clashing appointments are listed. */
@Composable
private fun ClashCard(clashes: List<String>) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }, // TalkBack announces the clash
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("This time clashes with:", style = MaterialTheme.typography.titleSmall)
            clashes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            Text("Choose another time or staff member. Back-to-back is fine.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Preview(showBackground = true, name = "Book appointment: clash")
@Composable
private fun AppointmentFormClashPreview() {
    HospiceCareTheme {
        AppointmentFormContent(
            state = AppointmentFormUiState(
                loading = false,
                values = mapOf(
                    AppointmentField.PATIENT to "p1", AppointmentField.STAFF to "s1",
                    AppointmentField.DATE to "03/12/2026", AppointmentField.START to "10:30",
                    AppointmentField.END to "11:30", AppointmentField.TYPE to "HOME_VISIT",
                    AppointmentField.LOCATION to "Patient's home",
                ),
                patients = listOf(Choice("p1", "Example, Ada")),
                staff = listOf(Choice("s1", "Test Nurse (Nurse)")),
                clashes = listOf("03/12/2026 10:00–11:00: Sample, Bilal with Test Nurse (same staff member)"),
            ),
            onBack = {}, onChange = { _, _ -> }, onSave = {},
        )
    }
}

@Preview(showBackground = true, name = "Book appointment: inline errors")
@Composable
private fun AppointmentFormErrorsPreview() {
    HospiceCareTheme {
        AppointmentFormContent(
            state = AppointmentFormUiState(
                loading = false,
                values = AppointmentField.entries.associateWith { "" } +
                    (AppointmentField.START to "11:00") + (AppointmentField.END to "10:00"),
                touched = AppointmentField.entries.toSet(),
                errors = mapOf(
                    AppointmentField.PATIENT to "Choose a patient",
                    AppointmentField.END to "End time must be after the start time",
                    AppointmentField.LOCATION to "Location is required",
                ),
            ),
            onBack = {}, onChange = { _, _ -> }, onSave = {},
        )
    }
}
