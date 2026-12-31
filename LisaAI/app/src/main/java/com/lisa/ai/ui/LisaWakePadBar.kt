package com.lisa.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun LisaWakePadBar(
    alwaysOnEnabled: Boolean,
    modelReady: Boolean,
    onToggleAlwaysOn: (Boolean) -> Unit,
    onTriggerWakeNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = alwaysOnEnabled,
            onClick = { onToggleAlwaysOn(!alwaysOnEnabled) },
            label = {
                Text(
                    text = if (alwaysOnEnabled) "Wake Pad: ON" else "Wake Pad: OFF",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            modifier = Modifier.weight(1f),
        )

        OutlinedButton(
            onClick = onTriggerWakeNow,
        ) {
            Text(
                text = if (modelReady) "Hey Lisa Ready" else "Wake Pack Pending",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
