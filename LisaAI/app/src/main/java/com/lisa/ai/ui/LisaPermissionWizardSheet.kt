package com.lisa.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun LisaPermissionWizardCard(
    status: LisaPermissionStatus,
    onRequestMicAndNotif: () -> Unit,
    onOpenOverlay: () -> Unit,
    onOpenAppDetailsRestricted: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Lisa Setup (1-Time Permissions)",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Sideloaded APK par Accessibility ON karne se pehle App Info me Restricted Settings allow karni padti hai.",
                style = MaterialTheme.typography.bodySmall,
            )

            PermissionStepRow(
                title = "1. Mic & Notifications",
                done = status.micGranted && status.notificationsGranted,
                actionLabel = "Allow",
                onClick = onRequestMicAndNotif,
            )
            PermissionStepRow(
                title = "2. Edge Glow Overlay",
                done = status.overlayGranted,
                actionLabel = "Overlay",
                onClick = onOpenOverlay,
            )
            PermissionStepRow(
                title = "3. Restricted Settings (App Info)",
                done = status.accessibilityEnabled,
                actionLabel = "App Info",
                onClick = onOpenAppDetailsRestricted,
            )
            PermissionStepRow(
                title = "4. Lisa AI Automation (Accessibility)",
                done = status.accessibilityEnabled,
                actionLabel = "Open",
                onClick = onOpenAccessibility,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(onClick = onDismiss) {
                    Text(if (status.allReady) "Done" else "Baad me")
                }
            }
        }
    }
}

@Composable
private fun PermissionStepRow(
    title: String,
    done: Boolean,
    actionLabel: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = if (done) "$title  ✓" else title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (!done) {
            Button(onClick = onClick) {
                Text(actionLabel)
            }
        }
    }
}
