package com.eastwest.hospicecare.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.security.DatabaseKeyException.Reason

/**
 * Shown instead of the app when the encrypted database cannot be opened (US-17).
 * There is deliberately no way past it: the app never falls back to an empty or
 * unencrypted database. It shows a reason code for support, never key material.
 */
@Composable
fun DatabaseErrorScreen(reason: Reason?, onClose: () -> Unit) {
    val message = when (reason) {
        Reason.MIGRATION_FAILED ->
            "The records on this device could not be moved into encrypted storage. " +
                "Nothing has been changed or deleted. Close the app and open it again; " +
                "if this keeps happening, contact your administrator."
        null ->
            "The encrypted records on this device could not be opened. Close the app and " +
                "open it again; if this keeps happening, contact your administrator."
        else ->
            "The encryption key that protects the records on this device is missing or no " +
                "longer valid, so the records cannot be read. For your patients' safety the app " +
                "will not open without it. Contact your administrator. Do not clear the app's data " +
                "or reinstall it unless they ask you to: that deletes the local records."
    }
    Scaffold { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Cannot open HospiceCare records", style = MaterialTheme.typography.headlineSmall)
            Text(message, style = MaterialTheme.typography.bodyLarge)
            Text(
                "Error code: ${reason?.name ?: "DATABASE_OPEN_FAILED"}",
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onClose) { Text("Close app") }
        }
    }
}
