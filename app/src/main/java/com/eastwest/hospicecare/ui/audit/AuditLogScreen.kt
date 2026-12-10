package com.eastwest.hospicecare.ui.audit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.AuditOutcome
import com.eastwest.hospicecare.ui.appointments.Choice
import com.eastwest.hospicecare.ui.appointments.ChoiceField
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

@Composable
fun AuditLogScreen(viewModel: AuditLogViewModel, onBack: () -> Unit) {
    val items by viewModel.items.collectAsState()
    val action by viewModel.action.collectAsState()
    val actor by viewModel.actor.collectAsState()
    val actions by viewModel.actionChoices.collectAsState()
    val actors by viewModel.actorChoices.collectAsState()
    val accessDenied by viewModel.accessDenied.collectAsState()
    AuditLogContent(
        items = items,
        action = action,
        actor = actor,
        actions = actions,
        actors = actors,
        accessDenied = accessDenied,
        onBack = onBack,
        onActionFilter = viewModel::onActionFilter,
        onActorFilter = viewModel::onActorFilter,
    )
}

/** Read-only: two filters and a list. No row can be tapped, edited or deleted. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditLogContent(
    items: List<AuditLogItem>,
    action: String?,
    actor: String?,
    actions: List<Choice>,
    actors: List<Choice>,
    accessDenied: Boolean,
    onBack: () -> Unit,
    onActionFilter: (String) -> Unit,
    onActorFilter: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Audit log") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        if (accessDenied) {
            AccessDeniedMessage(Modifier.padding(padding))
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                ChoiceField(
                    label = "Action",
                    selectedId = action ?: AuditLogViewModel.ANY,
                    choices = actions,
                    onSelect = onActionFilter,
                    modifier = Modifier.weight(1f),
                )
                ChoiceField(
                    label = "User",
                    selectedId = actor ?: AuditLogViewModel.ANY,
                    choices = actors,
                    onSelect = onActorFilter,
                    modifier = Modifier.weight(1f),
                )
            }
            if (items.isEmpty()) {
                Text("No entries match these filters.", modifier = Modifier.padding(16.dp))
            } else {
                LazyColumn {
                    items(items, key = { it.id }) { item ->
                        AuditRowView(item)
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditRowView(item: AuditLogItem) {
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        // One TalkBack item per entry, read top to bottom.
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.action, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(
                item.outcome.name,
                style = MaterialTheme.typography.labelLarge,
                // Colour is a second cue only; the word itself carries the meaning.
                color = if (item.outcome == AuditOutcome.SUCCESS) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
            )
        }
        Text("${item.time}  ·  ${item.actor}", style = MaterialTheme.typography.bodyMedium)
        Text(item.entity, style = MaterialTheme.typography.bodySmall)
    }
}

@Preview(showBackground = true, name = "Audit log")
@Composable
private fun AuditLogPreview() {
    HospiceCareTheme {
        AuditLogContent(
            items = listOf(
                AuditLogItem(3, "03/12/2026 10:15:02", "Test Nurse", "PATIENT_READ", "PATIENT 7c1e…", AuditOutcome.DENIED),
                AuditLogItem(2, "03/12/2026 10:14:40", "Test Nurse", "LOGIN", "STAFF 51ab…", AuditOutcome.SUCCESS),
                AuditLogItem(1, "03/12/2026 10:14:31", "Not signed in", "LOGIN", "STAFF 51ab…", AuditOutcome.FAILED),
            ),
            action = null, actor = null,
            actions = listOf(Choice("", "All actions")), actors = listOf(Choice("", "All users")),
            accessDenied = false, onBack = {}, onActionFilter = {}, onActorFilter = {},
        )
    }
}
