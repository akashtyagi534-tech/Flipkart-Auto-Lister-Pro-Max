package com.lisa.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

enum class LisaDrawerAction(val label: String, val subtitle: String) {
    HOME("Home", "Voice & Chat"),
    SKILLS("Skills & Market", "Installed skills"),
    JOURNAL("Journal & Memory", "Saved notes"),
    ACCESSIBILITY("Accessibility", "Automation setup"),
    BROWSER("Browser", "Quick web"),
    CODING("Coding / Terminal", "Dev helpers"),
    GAMES("Games", "Mini play"),
    PC_PHONE("PC / Phone", "Device bridge"),
    API_KEY("API Key Settings", "Encrypted storage"),
}

@Composable
fun LisaSideDrawerContent(
    selected: LisaDrawerAction = LisaDrawerAction.HOME,
    onSelect: (LisaDrawerAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalDrawerSheet(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "LISA AI",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text = "Voice-first companion • Offline + Cloud",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))

            LisaDrawerAction.entries.forEach { action ->
                NavigationDrawerItem(
                    label = {
                        Column {
                            Text(text = action.label, style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = action.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    selected = action == selected,
                    onClick = { onSelect(action) },
                )
            }
        }
    }
}
