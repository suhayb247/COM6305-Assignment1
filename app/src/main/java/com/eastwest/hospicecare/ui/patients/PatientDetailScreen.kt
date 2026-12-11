package com.eastwest.hospicecare.ui.patients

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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.CareTeamMember
import com.eastwest.hospicecare.data.entity.NextOfKin
import com.eastwest.hospicecare.data.entity.Patient
import com.eastwest.hospicecare.data.entity.PatientStatus
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.common.label
import com.eastwest.hospicecare.ui.common.formatEpochDay
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

@Composable
fun PatientDetailScreen(
    viewModel: PatientDetailViewModel,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onArchived: () -> Unit,
    onAppointments: () -> Unit = {},
    onCareRecords: () -> Unit = {},
    onCarePlan: () -> Unit = {},
) {
    // Reload every time this screen enters composition, including coming back from Edit.
    LaunchedEffect(Unit) { viewModel.load() }
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state.archived) { if (state.archived) onArchived() }
    PatientDetailContent(
        state = state,
        onBack = onBack,
        onEdit = onEdit,
        onArchive = { viewModel.archive(it) },
        onAppointments = onAppointments,
        onCareRecords = onCareRecords,
        onCarePlan = onCarePlan,
        careTeamActions = CareTeamActions(
            onOpenAdd = viewModel::loadAssignable,
            onAdd = { viewModel.addToCareTeam(it) },
            onRemove = { viewModel.removeFromCareTeam(it) },
        ),
    )
}

/** Care-team callbacks, grouped so the content function keeps a short parameter list. */
class CareTeamActions(
    val onOpenAdd: () -> Unit = {},
    val onAdd: (staffId: String) -> Unit = {},
    val onRemove: (staffId: String) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatientDetailContent(
    state: PatientDetailUiState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onArchive: (PatientStatus) -> Unit,
    careTeamActions: CareTeamActions = CareTeamActions(),
    onAppointments: () -> Unit = {},
    onCareRecords: () -> Unit = {},
    onCarePlan: () -> Unit = {},
) {
    // rememberSaveable keeps the dialogs open across a screen rotation.
    var showArchiveDialog by rememberSaveable { mutableStateOf(false) }
    var showAddDialog by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Patient") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
                actions = {
                    if (state.patient != null && state.canEdit) {
                        IconButton(onClick = onEdit) {
                            Icon(painterResource(R.drawable.ic_edit), contentDescription = "Edit patient")
                        }
                    }
                },
            )
        },
    ) { padding ->
        val patient = state.patient
        when {
            state.loading -> CircularProgressIndicator(Modifier.padding(padding).padding(24.dp))
            state.accessDenied -> AccessDeniedMessage(Modifier.padding(padding))
            patient == null -> Text("Patient not found.", Modifier.padding(padding).padding(16.dp))
            else -> Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Text(
                    "${patient.firstName} ${patient.lastName}",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                DetailLine("Hospice number", patient.hospiceNumber)
                DetailLine("NHS-format number", patient.nhsFormatNumber.chunkedNhs())
                DetailLine("Date of birth", formatEpochDay(patient.dateOfBirth))
                DetailLine("Phone", patient.phone)
                DetailLine("Address", patient.address)
                DetailLine("Referral date", formatEpochDay(patient.referralDate))
                DetailLine("Admission date", formatEpochDay(patient.admissionDate))

                Text(
                    "Next of kin",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                )
                if (state.nextOfKin.isEmpty()) Text("None recorded")
                state.nextOfKin.forEach { kin ->
                    DetailLine(kin.relationship, "${kin.name}, ${kin.phone}")
                }

                CareTeamSection(
                    members = state.careTeam,
                    canManage = state.canManageCareTeam,
                    onRemove = careTeamActions.onRemove,
                    onAddClick = {
                        careTeamActions.onOpenAdd()
                        showAddDialog = true
                    },
                )

                // This patient's appointments (US-11). Shown to every role that can open the
                // patient; the appointment list is scoped again by the repository.
                OutlinedButton(
                    onClick = onAppointments,
                    modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
                ) { Text("Appointments") }

                // Care records and care plan (US-14 to US-16). Only for roles with
                // CARE_RECORD_READ (Clinician, Nurse, HCA): a Receptionist or Admin
                // never sees the section, and CareRecordRepository refuses them anyway.
                if (state.canReadCareRecords) {
                    CareRecordsSection(state.canReadCarePlan, onCareRecords, onCarePlan)
                }

                // Archive, never delete (US-05). Outlined so it is less prominent than Edit.
                // Receptionist only (matrix); hidden for everyone else.
                if (state.canArchive) {
                    OutlinedButton(
                        onClick = { showArchiveDialog = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).padding(top = 16.dp),
                    ) { Text("Archive patient") }
                }
            }
        }
    }

    if (showAddDialog) {
        AddCareTeamDialog(
            candidates = state.assignable,
            onConfirm = { staffId ->
                showAddDialog = false
                careTeamActions.onAdd(staffId)
            },
            onDismiss = { showAddDialog = false },
        )
    }

    if (showArchiveDialog) {
        ArchiveDialog(
            onConfirm = { status ->
                showArchiveDialog = false
                onArchive(status)
            },
            onDismiss = { showArchiveDialog = false },
        )
    }
}

/** Confirmation dialog: the user must choose why the patient is being archived. */
@Composable
private fun ArchiveDialog(onConfirm: (PatientStatus) -> Unit, onDismiss: () -> Unit) {
    var choice by rememberSaveable { mutableStateOf(PatientStatus.DISCHARGED) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Archive this patient?") },
        text = {
            Column(Modifier.selectableGroup()) { // TalkBack reads the options as one group
                Text("The record is kept but hidden from the patient list. Choose a reason:")
                listOf(PatientStatus.DISCHARGED to "Discharged", PatientStatus.DECEASED to "Deceased")
                    .forEach { (status, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = MinTouchTarget)
                                // The whole row is the touch target, not just the small radio circle.
                                .selectable(selected = choice == status, role = Role.RadioButton) { choice = status },
                        ) {
                            RadioButton(selected = choice == status, onClick = null) // row handles the click
                            Text(label, Modifier.padding(start = 8.dp))
                        }
                    }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(choice) }) { Text("Archive") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Who is caring for this patient (US-04). Everyone allowed to open the patient
 * can see the team; only Admins and Clinicians on the team see Add/Remove.
 */
@Composable
private fun CareTeamSection(
    members: List<CareTeamMember>,
    canManage: Boolean,
    onRemove: (String) -> Unit,
    onAddClick: () -> Unit,
) {
    Text(
        "Care team",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
    if (members.isEmpty()) Text("No one assigned yet")
    members.forEach { member ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(member.displayName, style = MaterialTheme.typography.bodyLarge)
                Text(member.role.label(), style = MaterialTheme.typography.labelMedium)
            }
            if (canManage) {
                // The label names the person, so TalkBack says "Remove Nina Sample", not just "Remove".
                TextButton(
                    onClick = { onRemove(member.staffId) },
                    modifier = Modifier.semantics { contentDescription = "Remove ${member.displayName}" },
                ) { Text("Remove") }
            }
        }
    }
    if (canManage) {
        OutlinedButton(
            onClick = onAddClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
        ) { Text("Add to care team") }
    }
}

@Composable
private fun CareRecordsSection(canReadCarePlan: Boolean, onCareRecords: () -> Unit, onCarePlan: () -> Unit) {
    Text(
        "Care records",
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
    )
    OutlinedButton(
        onClick = onCareRecords,
        modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
    ) { Text("Observations, symptoms and notes") }
    if (canReadCarePlan) {
        OutlinedButton(
            onClick = onCarePlan,
            modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
        ) { Text("Care plan") }
    }
}

/** Pick one active Clinician, Nurse or HCA to add. */
@Composable
private fun AddCareTeamDialog(
    candidates: List<CareTeamMember>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var choice by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to care team") },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                if (candidates.isEmpty()) Text("No other active clinical staff to add.")
                candidates.forEach { person ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MinTouchTarget)
                            .selectable(selected = choice == person.staffId, role = Role.RadioButton) {
                                choice = person.staffId
                            },
                    ) {
                        RadioButton(selected = choice == person.staffId, onClick = null)
                        Text("${person.displayName} (${person.role.label()})", Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { choice?.let(onConfirm) }, enabled = choice != null) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    // One semantics node per line, so TalkBack reads "Phone, 07700 900123" together.
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** "9990000018" -> "999 000 0018", the usual way NHS numbers are written. */
private fun String.chunkedNhs(): String =
    if (length == 10) "${substring(0, 3)} ${substring(3, 6)} ${substring(6)}" else this

private val previewPatient = Patient(
    id = "preview", hospiceNumber = "HC-104233", nhsFormatNumber = "9990000018",
    firstName = "Ada", lastName = "Example", dateOfBirth = -10520, phone = "07700 900123",
    address = "1 Sample Street, Leeds", referralDate = 20777, admissionDate = 20782,
    createdAt = 0, updatedAt = 0,
)

@Preview(showBackground = true, name = "Patient detail")
@Composable
private fun PatientDetailPreview() {
    HospiceCareTheme {
        PatientDetailContent(
            state = PatientDetailUiState(
                loading = false,
                patient = previewPatient,
                nextOfKin = listOf(NextOfKin("k1", "preview", "Ben Example", "Son", "07700 900456")),
                careTeam = listOf(CareTeamMember("s1", "Nina Sample", com.eastwest.hospicecare.data.entity.Role.NURSE)),
                canManageCareTeam = true,
                canEdit = true,
                canArchive = true,
            ),
            onBack = {}, onEdit = {}, onArchive = {},
        )
    }
}

@Preview(showBackground = true, name = "Patient detail, Nurse (care records section)")
@Composable
private fun PatientDetailNursePreview() {
    HospiceCareTheme {
        PatientDetailContent(
            state = PatientDetailUiState(
                loading = false,
                patient = previewPatient,
                canEdit = true,
                canReadCareRecords = true,
                canReadCarePlan = true,
            ),
            onBack = {}, onEdit = {}, onArchive = {},
        )
    }
}

@Preview(showBackground = true, name = "Archive confirmation")
@Composable
private fun ArchiveDialogPreview() {
    HospiceCareTheme { ArchiveDialog(onConfirm = {}, onDismiss = {}) }
}
