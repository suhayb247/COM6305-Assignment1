package com.eastwest.hospicecare.ui.carerecords

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.data.entity.CareRecordType
import com.eastwest.hospicecare.domain.CarePlanInput
import com.eastwest.hospicecare.domain.CareRecordRules
import com.eastwest.hospicecare.domain.PlaceOfCare
import com.eastwest.hospicecare.ui.appointments.Choice
import com.eastwest.hospicecare.ui.appointments.ChoiceField
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.MinTouchTarget
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme
import java.time.ZoneId
import java.time.ZoneOffset

/** Care plan callbacks, grouped to keep the parameter list short. */
class CarePlanActions(
    val onBack: () -> Unit = {},
    val onEdit: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onGoals: (String) -> Unit = {},
    val onPlace: (PlaceOfCare) -> Unit = {},
    val onWishes: (String) -> Unit = {},
    val onSave: () -> Unit = {},
    /** Opens the version history of the plan. */
    val onHistory: (recordId: String) -> Unit = {},
)

@Composable
fun CarePlanScreen(viewModel: CarePlanViewModel, onBack: () -> Unit, onHistory: (String) -> Unit) {
    LaunchedEffect(Unit) { viewModel.load() }
    val state by viewModel.state.collectAsState()
    CarePlanContent(
        state = state,
        zone = viewModel.clock.zone,
        actions = CarePlanActions(
            onBack = onBack,
            onEdit = viewModel::startEditing,
            onCancel = viewModel::cancelEditing,
            onGoals = viewModel::onGoals,
            onPlace = viewModel::onPlace,
            onWishes = viewModel::onWishes,
            onSave = viewModel::save,
            onHistory = onHistory,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarePlanContent(state: CarePlanUiState, zone: ZoneId, actions: CarePlanActions) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(CareRecordType.CARE_PLAN.label()) },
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
                if (state.editing) PlanEditor(state, actions) else PlanView(state, zone, actions)
            }
        }
    }
}

@Composable
private fun PlanView(state: CarePlanUiState, zone: ZoneId, actions: CarePlanActions) {
    val plan = state.plan
    val current = state.current
    state.message?.let { Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    if (plan == null || current == null) {
        Text("No care plan has been written yet.")
    } else {
        Text("Version ${current.version}: ${current.byline(zone)}", style = MaterialTheme.typography.labelMedium)
        Section(CareRecordRules.GOALS, plan.goals)
        Section(CareRecordRules.PLACE_OF_CARE, plan.preferredPlaceOfCare.label)
        Section(CareRecordRules.WISHES, plan.endOfLifeWishes.ifBlank { "None recorded" })
    }
    if (state.canEdit) {
        PrimaryButton(if (plan == null) "Create care plan" else "Edit care plan", actions.onEdit)
    }
    if (current != null && current.version > 1) {
        OutlinedButton(
            onClick = { actions.onHistory(current.id) },
            modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget),
        ) { Text("View history (${current.version} versions)") }
    }
}

@Composable
private fun Section(title: String, body: String) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(body, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Clinician only. Saving creates a new version; the current one stays in the history. */
@Composable
private fun PlanEditor(state: CarePlanUiState, actions: CarePlanActions) {
    val draft = state.draft
    OutlinedTextField(
        value = draft.goals,
        onValueChange = actions.onGoals,
        label = { Text(CareRecordRules.GOALS) },
        minLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
    ChoiceField(
        label = CareRecordRules.PLACE_OF_CARE,
        selectedId = draft.preferredPlaceOfCare.name,
        choices = PlaceOfCare.entries.map { Choice(it.name, it.label) },
        onSelect = { id -> actions.onPlace(PlaceOfCare.valueOf(id)) },
    )
    OutlinedTextField(
        value = draft.endOfLifeWishes,
        onValueChange = actions.onWishes,
        label = { Text(CareRecordRules.WISHES) },
        supportingText = { Text("For example who should be present, music, faith, or anything to avoid") },
        minLines = 3,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
    state.error?.let {
        Text(
            it,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite; error(it) },
        )
    }
    PrimaryButton("Save new version", actions.onSave, busy = state.busy)
    OutlinedButton(onClick = actions.onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)) {
        Text("Cancel")
    }
}

private val previewPlan = CarePlanInput(
    goals = "Keep comfortable at home; manage breakthrough pain",
    preferredPlaceOfCare = PlaceOfCare.HOME,
    endOfLifeWishes = "Family present; quiet music",
)

@Preview(showBackground = true, name = "Care plan (clinician view)")
@Composable
private fun CarePlanPreview() {
    HospiceCareTheme {
        CarePlanContent(
            state = CarePlanUiState(
                loading = false,
                current = previewRow("p2", CareRecordType.CARE_PLAN, CareRecordRules.carePlanContent(previewPlan), version = 2),
                plan = previewPlan,
                canEdit = true,
            ),
            zone = ZoneOffset.UTC,
            actions = CarePlanActions(),
        )
    }
}

@Preview(showBackground = true, name = "Care plan editor")
@Composable
private fun CarePlanEditorPreview() {
    HospiceCareTheme {
        CarePlanContent(
            state = CarePlanUiState(loading = false, canEdit = true, editing = true, draft = previewPlan),
            zone = ZoneOffset.UTC,
            actions = CarePlanActions(),
        )
    }
}
