package com.eastwest.hospicecare.ui.carerecords

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.CareRecordRow
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme
import java.time.ZoneId
import java.time.ZoneOffset

/** Navigation out of the timeline, grouped to keep the parameter list short. */
class CareRecordsActions(
    val onBack: () -> Unit = {},
    val onFilter: (CareRecordType?) -> Unit = {},
    /** Opens the editor for a new record of this type. */
    val onAdd: (CareRecordType) -> Unit = {},
    /** Opens the version history of this record. */
    val onOpen: (recordId: String) -> Unit = {},
    val onCarePlan: () -> Unit = {},
)

@Composable
fun CareRecordsScreen(viewModel: CareRecordsViewModel, actions: CareRecordsActions) {
    val state by viewModel.state.collectAsState()
    CareRecordsContent(
        state = state,
        zone = viewModel.clock.zone,
        actions = CareRecordsActions(
            onBack = actions.onBack,
            onFilter = viewModel::setFilter,
            onAdd = actions.onAdd,
            onOpen = actions.onOpen,
            onCarePlan = actions.onCarePlan,
        ),
    )
}

/** Timeline (US-14): newest first, latest version of each record, filter by type. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CareRecordsContent(state: CareRecordsUiState, zone: ZoneId, actions: CareRecordsActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Care records") },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        when {
            state.accessDenied -> AccessDeniedMessage(Modifier.padding(padding))
            state.loading -> CircularProgressIndicator(Modifier.padding(padding).padding(24.dp))
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            ) {
                item { AddButtons(state, actions) }
                item { FilterRow(state.filter, actions.onFilter) }
                if (state.records.isEmpty()) {
                    item { Text("No records yet.", Modifier.padding(vertical = 8.dp)) }
                }
                items(state.records, key = { it.id }) { record ->
                    RecordCard(record, zone, onClick = { actions.onOpen(record.id) })
                }
            }
        }
    }
}

/** Only the buttons this role may use (the repository refuses the rest anyway). */
@Composable
private fun AddButtons(state: CareRecordsUiState, actions: CareRecordsActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        if (state.canOpenCarePlan) {
            OutlinedButton(onClick = actions.onCarePlan, modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)) {
                Text("Care plan")
            }
        }
        if (state.canAddObservation) {
            OutlinedButton(
                onClick = { actions.onAdd(CareRecordType.OBSERVATION) },
                modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
            ) { Text("Add observation") }
        }
        if (state.canAddNote) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { actions.onAdd(CareRecordType.SYMPTOM) },
                    modifier = Modifier.weight(1f).heightIn(min = MinTouchTarget),
                ) { Text("Add symptom") }
                OutlinedButton(
                    onClick = { actions.onAdd(CareRecordType.NOTE) },
                    modifier = Modifier.weight(1f).heightIn(min = MinTouchTarget),
                ) { Text("Add note") }
            }
        }
    }
}

private val FILTERS = listOf(null, CareRecordType.OBSERVATION, CareRecordType.SYMPTOM, CareRecordType.NOTE)

@Composable
private fun FilterRow(selected: CareRecordType?, onFilter: (CareRecordType?) -> Unit) {
    // Scrolls sideways if the chips do not fit (large font sizes).
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        FILTERS.forEach { type ->
            FilterChip(
                selected = selected == type,
                onClick = { onFilter(type) },
                label = { Text(type?.label() ?: "All") },
                modifier = Modifier.heightIn(min = MinTouchTarget),
            )
        }
    }
}

@Composable
private fun RecordCard(record: CareRecordRow, zone: ZoneId, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            // The whole card opens the history; TalkBack reads it as one button.
            .clickable(onClickLabel = "View history", role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {},
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val amended = if (record.version > 1) " · amended (version ${record.version})" else ""
            Text(record.type.label() + amended, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Text(record.byline(zone), style = MaterialTheme.typography.labelMedium)
            Text(record.content, style = MaterialTheme.typography.bodyMedium, maxLines = 6)
        }
    }
}

@Preview(showBackground = true, name = "Care records timeline")
@Composable
private fun CareRecordsPreview() {
    HospiceCareTheme {
        CareRecordsContent(
            state = CareRecordsUiState(
                loading = false,
                canAddObservation = true,
                canAddNote = true,
                canOpenCarePlan = true,
                records = listOf(
                    previewRow("n1", CareRecordType.NOTE, "Settled after lunch. Family visiting.", version = 2),
                    previewRow(
                        "o1", CareRecordType.OBSERVATION,
                        "Pain score: 3\nBreathing: Comfortable at rest\nNutrition: Small meals\nOther notes:",
                        painScore = 3, minutesAgo = 90,
                    ),
                ),
            ),
            zone = ZoneOffset.UTC,
            actions = CareRecordsActions(),
        )
    }
}

@Preview(showBackground = true, name = "Care records, HCA (observations only)")
@Composable
private fun CareRecordsHcaPreview() {
    HospiceCareTheme {
        CareRecordsContent(
            state = CareRecordsUiState(loading = false, canAddObservation = true, canOpenCarePlan = true),
            zone = ZoneOffset.UTC,
            actions = CareRecordsActions(),
        )
    }
}
