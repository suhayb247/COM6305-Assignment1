package com.eastwest.hospicecare.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.data.entity.Role

/**
 * Shown when the repository says Denied (US-10). The wording is neutral on
 * purpose: it does not say WHY (wrong role, not on the care team) or whether the
 * record exists, so it gives nothing away to someone probing for patients.
 */
@Composable
fun AccessDeniedMessage(modifier: Modifier = Modifier) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }, // TalkBack announces it
    ) {
        Text("You don't have access to this", style = MaterialTheme.typography.titleMedium)
        Text(
            "If you need it for someone's care, ask an administrator or the patient's clinician.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** Role names as staff say them, for lists and the role picker. */
fun Role.label(): String = when (this) {
    Role.ADMIN -> "Administrator"
    Role.CLINICIAN -> "Clinician (Doctor)"
    Role.NURSE -> "Nurse"
    Role.HCA -> "Healthcare Assistant"
    Role.RECEPTIONIST -> "Receptionist"
}
