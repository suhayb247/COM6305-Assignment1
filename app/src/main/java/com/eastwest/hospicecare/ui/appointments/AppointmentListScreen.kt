package com.eastwest.hospicecare.ui.appointments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme
import java.time.LocalDate

@Composable
fun AppointmentListScreen(
    viewModel: AppointmentListViewModel,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onBook: (patientId: String?) -> Unit,
) {
    val items by viewModel.items.collectAsState()
    val date by viewModel.date.collectAsState()
    val patientId by viewModel.patientId.collectAsState()
    val patients by viewModel.patientChoices.collectAsState()
    val accessDenied by viewModel.accessDenied.collectAsState()
    AppointmentListContent(
        items = items,
        date = date,
        patientId = patientId,
        patients = patients,
        accessDenied = accessDenied,
        showBook = viewModel.canBook,
        onBack = onBack,
        onOpen = onOpen,
        onBook = { onBook(patientId) },
        filters = DateFilterActions(viewModel::previousDay, viewModel::nextDay, viewModel::today, viewModel::allDates),
        onPatientFilter = viewModel::onPatientFilter,
    )
}

/** Day-filter callbacks, grouped to keep the content function's parameter list short. */
class DateFilterActions(
    val previous: () -> Unit = {},
    val next: () -> Unit = {},
    val today: () -> Unit = {},
    val all: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppointmentListContent(
    items: List<AppointmentListItem>,
    date: LocalDate?,
    patientId: String?,
    patients: List<Choice>,
    accessDenied: Boolean,
    showBook: Boolean,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onBook: () -> Unit,
    filters: DateFilterActions = DateFilterActions(),
    onPatientFilter: (String?) -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Appointments") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
        floatingActionButton = {
            // Hidden for Admin and HCA (read-only); the repository refuses them anyway.
            if (showBook && !accessDenied) {
                ExtendedFloatingActionButton(
                    onClick = onBook,
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text("Book appointment") },
                )
            }
        },
    ) { padding ->
        if (accessDenied) {
            AccessDeniedMessage(Modifier.padding(padding))
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Day filter: previous / today / next, or all dates.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            ) {
                TextButton(onClick = filters.previous) { Text("Previous day") }
                Text(
                    date?.let { formatDate(it) } ?: "All dates",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = filters.next) { Text("Next day") }
            }
            Row(Modifier.padding(horizontal = 8.dp)) {
                TextButton(onClick = filters.today) { Text("Today") }
                TextButton(onClick = filters.all) { Text("All dates") }
                if (patientId != null) TextButton(onClick = { onPatientFilter(null) }) { Text("All patients") }
            }
            if (patients.isNotEmpty()) {
                ChoiceField(
                    label = "Patient",
                    selectedId = patientId,
                    choices = patients,
                    onSelect = onPatientFilter,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (items.isEmpty()) {
                Text(
                    "No appointments to show. You see only the appointments your role allows.",
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) { // room for the FAB
                    items(items, key = { it.id }) { item ->
                        AppointmentRowItem(item, onClick = { onOpen(item.id) })
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun AppointmentRowItem(item: AppointmentListItem, onClick: () -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .clickable(onClickLabel = "Open appointment", role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text("${item.date}  ${item.time}", style = MaterialTheme.typography.titleMedium)
        Text("${item.patientName} with ${item.staffName}", style = MaterialTheme.typography.bodyMedium)
        // Status is written out, not only shown as a colour (NFR-01).
        Text("${item.type} · ${item.location} · ${item.status.label()}", style = MaterialTheme.typography.bodySmall)
    }
}

@Preview(showBackground = true, name = "Appointments")
@Composable
private fun AppointmentListPreview() {
    HospiceCareTheme {
        AppointmentListContent(
            items = listOf(
                AppointmentListItem("1", "03/12/2026", "10:00–11:00", "Example, Ada", "Test Nurse",
                    "Home visit", "Patient's home", AppointmentStatus.BOOKED),
                AppointmentListItem("2", "03/12/2026", "14:00–14:30", "Sample, Bilal", "Test Doctor",
                    "Phone call", "Telephone", AppointmentStatus.CANCELLED),
            ),
            date = LocalDate.of(2026, 12, 3),
            patientId = null,
            patients = listOf(Choice("p1", "Example, Ada"), Choice("p2", "Sample, Bilal")),
            accessDenied = false,
            showBook = true,
            onBack = {}, onOpen = {}, onBook = {},
        )
    }
}

@Preview(showBackground = true, name = "Appointments: no access")
@Composable
private fun AppointmentListDeniedPreview() {
    HospiceCareTheme {
        AppointmentListContent(
            items = emptyList(), date = null, patientId = null, patients = emptyList(),
            accessDenied = true, showBook = false, onBack = {}, onOpen = {}, onBook = {},
        )
    }
}
