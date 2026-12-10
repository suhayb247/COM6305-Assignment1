package com.eastwest.hospicecare.ui.appointments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.data.entity.AppointmentStatus
import com.eastwest.hospicecare.data.entity.AppointmentType
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Appointments are stored as UTC instants (epoch millis); people read and type
// them in the phone's local time. These helpers do that conversion in one place.

private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun formatDate(millis: Long, zone: ZoneId): String = Instant.ofEpochMilli(millis).atZone(zone).format(DATE)

fun formatTime(millis: Long, zone: ZoneId): String = Instant.ofEpochMilli(millis).atZone(zone).format(TIME)

fun formatDate(date: LocalDate): String = date.format(DATE)

fun AppointmentType.label(): String = when (this) {
    AppointmentType.HOME_VISIT -> "Home visit"
    AppointmentType.CLINIC -> "Clinic"
    AppointmentType.PHONE_CALL -> "Phone call"
}

fun AppointmentStatus.label(): String = when (this) {
    AppointmentStatus.BOOKED -> "Booked"
    AppointmentStatus.COMPLETED -> "Completed"
    AppointmentStatus.CANCELLED -> "Cancelled"
}

/** One option in a [ChoiceField]: the id saved, and the text shown. */
data class Choice(val id: String, val label: String)

/**
 * A labelled "pick one" field: a full-width button showing the current choice,
 * which opens a menu. Used for the patient and staff pickers. The error is shown
 * as text under the button and announced by TalkBack, like LabeledTextField.
 */
@Composable
fun ChoiceField(
    label: String,
    selectedId: String?,
    choices: List<Choice>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.id == selectedId }?.label
    Column(modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(
                onClick = { open = true },
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MinTouchTarget)
                    .semantics { if (error != null) error(error) },
            ) { Text(selected ?: "Choose…") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                choices.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(choice.label) },
                        onClick = {
                            onSelect(choice.id)
                            open = false
                        },
                    )
                }
            }
        }
        if (error != null) {
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp),
            )
        }
    }
}
