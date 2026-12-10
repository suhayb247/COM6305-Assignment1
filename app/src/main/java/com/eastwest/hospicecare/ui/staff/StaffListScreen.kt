package com.eastwest.hospicecare.ui.staff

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.Role
import com.eastwest.hospicecare.data.entity.StaffStatus
import com.eastwest.hospicecare.data.entity.StaffSummary
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.common.label
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

@Composable
fun StaffListScreen(viewModel: StaffListViewModel, onBack: () -> Unit, onAddStaff: () -> Unit) {
    val state by viewModel.state.collectAsState()
    StaffListContent(state = state, onBack = onBack, onAddStaff = onAddStaff)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StaffListContent(state: StaffListUiState, onBack: () -> Unit, onAddStaff: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Staff accounts") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
        floatingActionButton = {
            if (!state.accessDenied && !state.loading) {
                ExtendedFloatingActionButton(
                    onClick = onAddStaff,
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    text = { Text("Add staff") },
                )
            }
        },
    ) { padding ->
        when {
            state.loading -> CircularProgressIndicator(Modifier.padding(padding).padding(24.dp))
            state.accessDenied -> AccessDeniedMessage(Modifier.padding(padding))
            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = 88.dp), // room for the FAB
                modifier = Modifier.fillMaxSize().padding(padding),
            ) {
                items(state.staff, key = { it.id }) { staff ->
                    StaffRow(staff, isYou = staff.id == state.currentUserId)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun StaffRow(staff: StaffSummary, isYou: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        // Merged, so TalkBack reads name, role and status as one item.
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (isYou) "${staff.displayName} (you)" else staff.displayName, style = MaterialTheme.typography.titleMedium)
            Text("${staff.username}  ·  ${staff.role.label()}", style = MaterialTheme.typography.bodyMedium)
            Text(staff.status.label(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun StaffStatus.label() = when (this) {
    StaffStatus.ACTIVE -> "Active"
    StaffStatus.DISABLED -> "Disabled"
    StaffStatus.LOCKED -> "Locked (too many failed logins)"
}

@Preview(showBackground = true, name = "Staff list")
@Composable
private fun StaffListPreview() {
    HospiceCareTheme {
        StaffListContent(
            state = StaffListUiState(
                loading = false,
                currentUserId = "1",
                staff = listOf(
                    StaffSummary("1", "a.admin", "Alex Example", Role.ADMIN, StaffStatus.ACTIVE),
                    StaffSummary("2", "n.sample", "Nina Sample", Role.NURSE, StaffStatus.DISABLED),
                ),
            ),
            onBack = {}, onAddStaff = {},
        )
    }
}
