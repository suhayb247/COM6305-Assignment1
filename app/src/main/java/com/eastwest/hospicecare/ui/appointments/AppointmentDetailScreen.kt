package com.eastwest.hospicecare.ui.appointments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.VisitView
import com.eastwest.hospicecare.data.entity.AppointmentRow
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.AppointmentType
import com.eastwest.hospicecare.domain.AppointmentRules
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
fun AppointmentDetailScreen(
    viewModel: AppointmentDetailViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
) {
    LaunchedEffect(Unit) { viewModel.load() }
    val state by viewModel.state.collectAsState()
    AppointmentDetailContent(
        state = state,
        zone = viewModel.clock.zone,
        onBack = onBack,
        onEdit = onEdit,
        actions = VisitActions(viewModel::onOutcomeChange, viewModel::checkIn, viewModel::checkOut, viewModel::cancel),
    )
}

/** Button callbacks, grouped to keep the content function's parameter list short. */
class VisitActions(
    val onOutcomeChange: (String) -> Unit = {},
    val onCheckIn: () -> Unit = {},
    val onCheckOut: () -> Unit = {},
    val onCancel: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppointmentDetailContent(
    state: AppointmentDetailUiState,
    zone: ZoneId,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    actions: VisitActions = VisitActions(),
) {
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Appointment") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.canEdit) {
                        IconButton(onClick = onEdit) {
                            Icon(painterResource(R.drawable.ic_edit), contentDescription = "Edit appointment")
                        }
                    }
                },
            )
        },
    ) { padding ->
        val row = state.appointment
        when {
            state.accessDenied -> AccessDeniedMessage(Modifier.padding(padding))
            state.loading || row == null -> CircularProgressIndicator(Modifier.padding(padding).padding(24.dp))
            else -> Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Text(
                    "${formatDate(row.startTime, zone)}  ${formatTime(row.startTime, zone)}–${formatTime(row.endTime, zone)}",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Line("Patient", "${row.patientLastName}, ${row.patientFirstName}")
                Line("Staff member", row.staffName)
                Line("Type", row.type.label())
                Line("Location", row.location)
                Line("Status", row.status.label())

                VisitSection(state, zone, actions)

                state.message?.let {
                    Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }

                // Cancel is a status change; nothing is deleted. Receptionist only (matrix "A").
                if (state.canCancel) {
                    OutlinedButton(
                        onClick = { confirmCancel = true },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).padding(top = 16.dp),
                    ) { Text("Cancel appointment") }
                }
            }
        }
    }

    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("Cancel this appointment?") },
            text = { Text("It stays in the list as Cancelled and frees the time slot.") },
            confirmButton = {
                TextButton(onClick = { confirmCancel = false; actions.onCancel() }) { Text("Cancel appointment") }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun VisitSection(state: AppointmentDetailUiState, zone: ZoneId, actions: VisitActions) {
    Text(
        "Visit",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
    val visit = state.visit
    if (visit == null) {
        Text("Not started")
    } else {
        Line("Checked in", formatTime(visit.checkIn, zone))
        Line("Checked out", visit.checkOut?.let { formatTime(it, zone) } ?: "In progress")
        when {
            visit.outcomeHidden -> Text("Outcome notes are not shown to your role.", style = MaterialTheme.typography.bodySmall)
            visit.outcome != null -> Line("Outcome", visit.outcome)
        }
    }
    if (state.canCheckIn) PrimaryButton("Check in now", actions.onCheckIn, busy = state.busy)
    if (state.canCheckOut) {
        OutlinedTextField(
            value = state.outcome,
            onValueChange = actions.onOutcomeChange,
            label = { Text("Outcome notes") },
            supportingText = { Text("${state.outcome.length} / ${AppointmentRules.OUTCOME_MAX_LENGTH}") },
            minLines = 3,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth(),
        )
        PrimaryButton("Check out now", actions.onCheckOut, enabled = state.outcome.isNotBlank(), busy = state.busy)
    }
}

@Composable
private fun Line(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

private val previewRow = AppointmentRow(
    "a1", "p1", "Ada", "Example", "s1", "Test Nurse", 1_796_288_400_000, 1_796_292_000_000,
    AppointmentType.HOME_VISIT, "Patient's home", AppointmentStatus.BOOKED,
)

@Preview(showBackground = true, name = "Appointment: visit in progress (Nurse)")
@Composable
private fun AppointmentDetailInProgressPreview() {
    HospiceCareTheme {
        AppointmentDetailContent(
            state = AppointmentDetailUiState(
                loading = false, appointment = previewRow,
                visit = VisitView(1_796_288_700_000, null, null, outcomeHidden = false),
                canCheckOut = true, outcome = "Comfortable, pain settled.",
            ),
            zone = ZoneOffset.UTC, onBack = {}, onEdit = {},
        )
    }
}

@Preview(showBackground = true, name = "Appointment: times only (Receptionist)")
@Composable
private fun AppointmentDetailTimesOnlyPreview() {
    HospiceCareTheme {
        AppointmentDetailContent(
            state = AppointmentDetailUiState(
                loading = false, appointment = previewRow.copy(status = AppointmentStatus.COMPLETED),
                visit = VisitView(1_796_288_700_000, 1_796_291_400_000, null, outcomeHidden = true),
            ),
            zone = ZoneOffset.UTC, onBack = {}, onEdit = {},
        )
    }
}
