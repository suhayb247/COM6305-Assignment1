package com.eastwest.hospicecare.ui.patients

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.R
import com.eastwest.hospicecare.ui.common.AccessDeniedMessage
import com.eastwest.hospicecare.ui.common.LabeledTextField
import com.eastwest.hospicecare.ui.common.PrimaryButton
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

@Composable
fun PatientFormScreen(
    viewModel: PatientFormViewModel,
    onBack: () -> Unit,
    onSaved: (patientId: String) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    LaunchedEffect(state.savedPatientId) { state.savedPatientId?.let(onSaved) }
    PatientFormContent(state = state, onChange = viewModel::onChange, onSave = viewModel::save, onBack = onBack)
}

private const val DATE_HINT = "DD/MM/YYYY"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PatientFormContent(
    state: PatientFormUiState,
    onChange: (PatientField, String) -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.isEdit) "Edit patient" else "Register patient") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        if (state.accessDenied) {
            AccessDeniedMessage(Modifier.padding(padding))
            return@Scaffold
        }
        if (state.loading) {
            CircularProgressIndicator(Modifier.padding(padding).padding(24.dp))
            return@Scaffold
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text(
                "Hospice number: ${state.hospiceNumber ?: "generated when you save"}",
                style = MaterialTheme.typography.bodyMedium,
            )

            SectionHeading("Patient details")
            // One small helper keeps every field wired the same way: label, value,
            // inline error from the ViewModel, and the right keyboard.
            @Composable
            fun Field(
                field: PatientField,
                label: String,
                keyboard: KeyboardType = KeyboardType.Text,
                hint: String? = null,
                caps: KeyboardCapitalization = KeyboardCapitalization.None,
                enabled: Boolean = true,
            ) = LabeledTextField(
                label = label,
                value = state.value(field),
                onValueChange = { onChange(field, it) },
                error = state.visibleError(field),
                hint = hint,
                keyboardType = keyboard,
                capitalization = caps,
                enabled = enabled,
            )

            Field(PatientField.FIRST_NAME, "First name", caps = KeyboardCapitalization.Words)
            Field(PatientField.LAST_NAME, "Last name", caps = KeyboardCapitalization.Words)
            Field(PatientField.NHS_NUMBER, "NHS-format number", KeyboardType.Number, "10 digits")
            Field(PatientField.DATE_OF_BIRTH, "Date of birth", KeyboardType.Ascii, DATE_HINT)
            Field(PatientField.PHONE, "Phone", KeyboardType.Phone, "UK number, for example 07700 900123")
            Field(PatientField.ADDRESS, "Address", caps = KeyboardCapitalization.Words)
            Field(PatientField.REFERRAL_DATE, "Referral date", KeyboardType.Ascii, DATE_HINT)
            Field(PatientField.ADMISSION_DATE, "Admission date", KeyboardType.Ascii, DATE_HINT)

            SectionHeading("Next of kin")
            // Read-only for roles that may not change next of kin (Clinician, Nurse).
            val kinEditable = state.canEditNextOfKin
            if (!kinEditable) Text("Only reception can change next-of-kin details.", style = MaterialTheme.typography.bodySmall)
            Field(PatientField.NOK_NAME, "Name", caps = KeyboardCapitalization.Words, enabled = kinEditable)
            Field(
                PatientField.NOK_RELATIONSHIP, "Relationship", hint = "For example Daughter",
                caps = KeyboardCapitalization.Words, enabled = kinEditable,
            )
            Field(PatientField.NOK_PHONE, "Phone", KeyboardType.Phone, enabled = kinEditable)

            PrimaryButton(
                text = if (state.isEdit) "Save changes" else "Register patient",
                onClick = onSave,
                enabled = state.canSave, // US-06: disabled until every field is valid
                busy = state.saving,
                modifier = Modifier.padding(top = 12.dp),
            )
            if (!state.canSave && !state.saving) {
                Text(
                    "Complete all fields correctly to save.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        // TalkBack users can jump between headings to move through the form quickly.
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

private val previewValues = mapOf(
    PatientField.FIRST_NAME to "Ada",
    PatientField.LAST_NAME to "Example",
    PatientField.NHS_NUMBER to "999 000 0018",
    PatientField.DATE_OF_BIRTH to "14/03/1941",
    PatientField.PHONE to "07700 900123",
    PatientField.ADDRESS to "1 Sample Street, Leeds",
    PatientField.REFERRAL_DATE to "20/11/2026",
    PatientField.ADMISSION_DATE to "25/11/2026",
    PatientField.NOK_NAME to "Ben Example",
    PatientField.NOK_RELATIONSHIP to "Son",
    PatientField.NOK_PHONE to "07700 900456",
)

@Preview(showBackground = true, heightDp = 1400, name = "Register: duplicate NHS number")
@Composable
private fun PatientFormDuplicatePreview() {
    HospiceCareTheme {
        PatientFormContent(
            state = PatientFormUiState(
                values = previewValues,
                duplicateNhsError = PatientFormViewModel.DUPLICATE_NHS,
            ),
            onChange = { _, _ -> }, onSave = {}, onBack = {},
        )
    }
}

@Preview(showBackground = true, heightDp = 1400, name = "Register: inline errors, 150% font", fontScale = 1.5f)
@Composable
private fun PatientFormErrorsPreview() {
    HospiceCareTheme {
        PatientFormContent(
            state = PatientFormUiState(
                values = previewValues + (PatientField.FIRST_NAME to "Ada2") + (PatientField.ADMISSION_DATE to "19/11/2026"),
                touched = setOf(PatientField.FIRST_NAME, PatientField.ADMISSION_DATE),
                errors = mapOf(
                    PatientField.FIRST_NAME to "Use letters, spaces, hyphens and apostrophes only",
                    PatientField.ADMISSION_DATE to "Admission date cannot be before the referral date",
                ),
            ),
            onChange = { _, _ -> }, onSave = {}, onBack = {},
        )
    }
}

@Preview(showBackground = true, heightDp = 1400, name = "Edit patient")
@Composable
private fun PatientFormEditPreview() {
    HospiceCareTheme {
        PatientFormContent(
            state = PatientFormUiState(isEdit = true, hospiceNumber = "HC-104233", values = previewValues),
            onChange = { _, _ -> }, onSave = {}, onBack = {},
        )
    }
}
