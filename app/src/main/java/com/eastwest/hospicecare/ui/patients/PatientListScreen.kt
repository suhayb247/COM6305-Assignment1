package com.eastwest.hospicecare.ui.patients

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

@Composable
fun PatientListScreen(
    viewModel: PatientListViewModel,
    onOpenPatient: (String) -> Unit,
    onRegister: () -> Unit,
    onManageStaff: () -> Unit,
    onAppointments: () -> Unit = {},
    onAuditLog: () -> Unit = {},
) {
    val patients by viewModel.patients.collectAsState()
    val query by viewModel.query.collectAsState()
    val userName by viewModel.userName.collectAsState()
    val accessDenied by viewModel.accessDenied.collectAsState()
    PatientListContent(
        userName = userName,
        query = query,
        patients = patients,
        onQueryChange = viewModel::onQueryChange,
        onOpenPatient = onOpenPatient,
        onRegister = onRegister,
        onLogout = viewModel::logout,
        showStaff = viewModel.canManageStaff,
        onManageStaff = onManageStaff,
        showRegister = viewModel.canRegister,
        accessDenied = accessDenied,
        onAppointments = onAppointments,
        showAudit = viewModel.canReadAudit,
        onAuditLog = onAuditLog,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatientListContent(
    userName: String,
    query: String,
    patients: List<PatientListItem>,
    onQueryChange: (String) -> Unit,
    onOpenPatient: (String) -> Unit,
    onRegister: () -> Unit,
    onLogout: () -> Unit,
    showStaff: Boolean = false,
    onManageStaff: () -> Unit = {},
    showRegister: Boolean = true,
    accessDenied: Boolean = false,
    onAppointments: () -> Unit = {},
    showAudit: Boolean = false,
    onAuditLog: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Patients")
                        if (userName.isNotEmpty()) {
                            Text("Signed in as $userName", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                actions = {
                    // Admin only (US-08). TextButton is 48dp tall and its text is its label.
                    // Every role may read some appointments (matrix); the repository scopes the list.
                    TextButton(onClick = onAppointments) { Text("Appointments") }
                    if (showStaff) TextButton(onClick = onManageStaff) { Text("Staff") }
                    // Admin only (US-18). AuditRepository refuses anyone else.
                    if (showAudit) TextButton(onClick = onAuditLog) { Text("Audit") }
                    // IconButton is 48dp by default; contentDescription is what TalkBack reads.
                    IconButton(onClick = onLogout) {
                        Icon(painterResource(R.drawable.ic_logout), contentDescription = "Log out")
                    }
                },
            )
        },
        floatingActionButton = {
            // Hidden for roles that cannot register; the repository refuses them anyway.
            if (showRegister) {
                ExtendedFloatingActionButton(
                    onClick = onRegister,
                    // The visible text labels the button, so the icon is decorative (null).
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text("Register patient") },
                )
            }
        },
    ) { padding ->
        if (accessDenied) {
            AccessDeniedMessage(Modifier.padding(padding))
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                label = { Text("Search by name") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (patients.isEmpty()) {
                Text(
                    if (query.isBlank()) "No active patients to show. Care staff see only patients on their care team." else "No patients match \"$query\".",
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) { // room for the FAB
                    items(patients, key = { it.id }) { patient ->
                        PatientRow(patient, onClick = { onOpenPatient(patient.id) })
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun PatientRow(patient: PatientListItem, onClick: () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            // Role.Button tells TalkBack the row is tappable ("double-tap to open patient").
            // clickable also merges the two lines of text, so TalkBack reads the row as one item.
            .clickable(onClickLabel = "Open patient", role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(patient.name, style = MaterialTheme.typography.titleMedium)
        Text(
            "${patient.hospiceNumber}  ·  Born ${patient.dateOfBirth}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Preview(showBackground = true, name = "Patient list")
@Composable
private fun PatientListPreview() {
    HospiceCareTheme {
        PatientListContent(
            userName = "Alex Example",
            query = "",
            patients = listOf(
                PatientListItem("1", "Example, Ada", "HC-104233", "14/03/1941"),
                PatientListItem("2", "Sample, Bilal", "HC-583120", "02/11/1952"),
                PatientListItem("3", "Testperson, Chloe", "HC-920044", "30/06/1938"),
            ),
            onQueryChange = {}, onOpenPatient = {}, onRegister = {}, onLogout = {},
        )
    }
}

@Preview(showBackground = true, name = "Patient list: no search results")
@Composable
private fun PatientListEmptyPreview() {
    HospiceCareTheme {
        PatientListContent(
            userName = "Alex Example", query = "zzz", patients = emptyList(),
            onQueryChange = {}, onOpenPatient = {}, onRegister = {}, onLogout = {},
        )
    }
}
