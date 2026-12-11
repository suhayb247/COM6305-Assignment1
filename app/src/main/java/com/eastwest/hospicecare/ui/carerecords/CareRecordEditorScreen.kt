package com.eastwest.hospicecare.ui.carerecords

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.domain.CareRecordRules
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

/** Every input on the editor, grouped so the content function keeps a short parameter list. */
class CareRecordEditorActions(
    val onBack: () -> Unit = {},
    val onText: (String) -> Unit = {},
    val onPainAssessed: (Boolean) -> Unit = {},
    val onPainScore: (Float) -> Unit = {},
    val onBreathing: (String) -> Unit = {},
    val onNutrition: (String) -> Unit = {},
    val onOtherNotes: (String) -> Unit = {},
    val onSave: () -> Unit = {},
)

@Composable
fun CareRecordEditorScreen(viewModel: CareRecordEditorViewModel, onBack: () -> Unit, onSaved: () -> Unit) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state.saved) { if (state.saved) onSaved() }
    CareRecordEditorContent(
        state = state,
        actions = CareRecordEditorActions(
            onBack = onBack,
            onText = viewModel::onText,
            onPainAssessed = viewModel::onPainAssessed,
            onPainScore = viewModel::onPainScore,
            onBreathing = viewModel::onBreathing,
            onNutrition = viewModel::onNutrition,
            onOtherNotes = viewModel::onOtherNotes,
            onSave = viewModel::save,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CareRecordEditorContent(state: CareRecordEditorUiState, actions: CareRecordEditorActions) {
    val title = if (state.amending) "Amend ${state.type.label().lowercase()}" else "Add ${state.type.label().lowercase()}"
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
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
            else -> Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                if (state.amending) {
                    Text(
                        "Saving adds a new version. The current version is kept and stays in the history.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (state.type == CareRecordType.OBSERVATION) ObservationFields(state, actions)
                else NoteField(if (state.type == CareRecordType.SYMPTOM) "Symptom" else "Care note", state.text, actions.onText)

                state.error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        // Announced by TalkBack as soon as it appears.
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite; error(it) },
                    )
                }
                PrimaryButton(if (state.amending) "Save new version" else "Save", actions.onSave, busy = state.busy)
            }
        }
    }
}

@Composable
private fun NoteField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        supportingText = { Text("${value.length} / ${CareRecordRules.CONTENT_MAX_LENGTH}") },
        minLines = 4,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** US-14: pain score 0-10 on a slider, then breathing, nutrition and other notes. */
@Composable
private fun ObservationFields(state: CareRecordEditorUiState, actions: CareRecordEditorActions) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            // The whole row toggles, not just the small box.
            .toggleable(value = state.painAssessed, role = Role.Checkbox, onValueChange = actions.onPainAssessed),
    ) {
        Checkbox(checked = state.painAssessed, onCheckedChange = null) // the row handles the click
        Text("Pain assessed", Modifier.padding(start = 8.dp))
    }
    if (state.painAssessed) {
        Text("Pain score: ${state.painScore} out of 10", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = state.painScore.toFloat(),
            onValueChange = actions.onPainScore,
            valueRange = 0f..10f,
            steps = 9, // 9 stops between 0 and 10, so only whole numbers can be chosen
            modifier = Modifier
                .fillMaxWidth()
                .semantics { stateDescription = "Pain score ${state.painScore} out of 10" },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("0 no pain", style = MaterialTheme.typography.labelMedium)
            Text("10 worst pain", style = MaterialTheme.typography.labelMedium)
        }
    }
    ObservationTextField(CareRecordRules.BREATHING, state.breathing, actions.onBreathing)
    ObservationTextField(CareRecordRules.NUTRITION, state.nutrition, actions.onNutrition)
    OutlinedTextField(
        value = state.otherNotes,
        onValueChange = actions.onOtherNotes,
        label = { Text(CareRecordRules.OTHER_NOTES) },
        minLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ObservationTextField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Preview(showBackground = true, name = "Add observation")
@Composable
private fun AddObservationPreview() {
    HospiceCareTheme {
        CareRecordEditorContent(
            CareRecordEditorUiState(type = CareRecordType.OBSERVATION, painScore = 4, breathing = "Comfortable at rest"),
            CareRecordEditorActions(),
        )
    }
}

@Preview(showBackground = true, name = "Amend note")
@Composable
private fun AmendNotePreview() {
    HospiceCareTheme {
        CareRecordEditorContent(
            CareRecordEditorUiState(type = CareRecordType.NOTE, amending = true, text = "Settled after lunch."),
            CareRecordEditorActions(),
        )
    }
}
