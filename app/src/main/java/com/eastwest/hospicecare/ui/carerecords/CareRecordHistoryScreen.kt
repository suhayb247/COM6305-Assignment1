package com.eastwest.hospicecare.ui.carerecords

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.CareRecordRow
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
fun CareRecordHistoryScreen(
    viewModel: CareRecordHistoryViewModel,
    onBack: () -> Unit,
    onAmend: (latestId: String) -> Unit,
) {
    LaunchedEffect(Unit) { viewModel.load() }
    val state by viewModel.state.collectAsState()
    CareRecordHistoryContent(state, viewModel.clock.zone, onBack, onAmend)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CareRecordHistoryContent(
    state: CareRecordHistoryUiState,
    zone: ZoneId,
    onBack: () -> Unit,
    onAmend: (String) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.current?.type?.label()?.let { "$it history" } ?: "History") },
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
            else -> LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            ) {
                val current = state.current
                if (state.canAmend && current != null) {
                    item { PrimaryButton("Amend (adds version ${current.version + 1})", { onAmend(current.id) }) }
                }
                items(state.versions, key = { it.id }) { version ->
                    VersionCard(version, isCurrent = version.id == current?.id, zone = zone)
                }
            }
        }
    }
}

/** One version. Earlier versions use a muted background so the current one stands out. */
@Composable
private fun VersionCard(row: CareRecordRow, isCurrent: Boolean, zone: ZoneId) {
    val colors = if (isCurrent) CardDefaults.cardColors() else CardDefaults.outlinedCardColors()
    Card(colors = colors, modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val label = "Version ${row.version}" + if (isCurrent) " (current)" else " (earlier)"
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Text(row.byline(zone), style = MaterialTheme.typography.labelMedium)
            Text(row.content, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Preview(showBackground = true, name = "Note history")
@Composable
private fun CareRecordHistoryPreview() {
    HospiceCareTheme {
        CareRecordHistoryContent(
            state = CareRecordHistoryUiState(
                loading = false,
                canAmend = true,
                versions = listOf(
                    previewRow("v2", CareRecordType.NOTE, "Settled after lunch. Family informed.", version = 2),
                    previewRow("v1", CareRecordType.NOTE, "Settled after lunch.", minutesAgo = 45),
                ),
            ),
            zone = ZoneOffset.UTC, onBack = {}, onAmend = {},
        )
    }
}
