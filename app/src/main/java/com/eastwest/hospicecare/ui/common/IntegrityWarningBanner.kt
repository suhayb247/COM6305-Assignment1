package com.eastwest.hospicecare.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eastwest.hospicecare.security.IntegrityIssue
import com.eastwest.hospicecare.ui.theme.HospiceCareTheme

/**
 * SR-16: shown on the login screen when a device integrity check failed.
 *
 * Deliberately has NO close button: it stays for as long as the login screen is
 * shown, so every user of a shared device sees it, not just the first. It warns and
 * does not block (see IntegrityChecker.kt for why). The wording says what was found
 * and what to do, without technical detail an attacker could use.
 */
@Composable
fun IntegrityWarningBanner(issues: Set<IntegrityIssue>, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        // One TalkBack announcement for the whole banner, read as soon as it appears.
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Security warning",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            issues.sortedBy { it.ordinal }.forEach {
                Text("• ${it.description}.", style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                "Patient information on this device may not be fully protected. " +
                    "You can still sign in if care requires it. This warning has been " +
                    "recorded; please report it to the IT administrator.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Preview(showBackground = true, name = "Integrity warning")
@Composable
private fun IntegrityWarningBannerPreview() {
    HospiceCareTheme {
        IntegrityWarningBanner(setOf(IntegrityIssue.ROOTED, IntegrityIssue.EMULATOR), Modifier.padding(16.dp))
    }
}
