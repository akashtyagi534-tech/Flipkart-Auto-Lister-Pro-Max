package com.lisa.ai.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class LisaQuickActionItem(
    val id: String,
    val label: String,
    val commandText: String,
)

@Composable
fun LisaQuickStatusStrip(
    dateLabel: String,
    batteryLabel: String,
    moodLabel: String,
    voiceStateLabel: String,
    actions: List<LisaQuickActionItem>,
    onActionClick: (LisaQuickActionItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(text = dateLabel, style = MaterialTheme.typography.labelMedium)
                Text(text = "•", style = MaterialTheme.typography.labelMedium)
                Text(text = batteryLabel, style = MaterialTheme.typography.labelMedium)
                Text(text = "•", style = MaterialTheme.typography.labelMedium)
                Text(text = "Mood: $moodLabel", style = MaterialTheme.typography.labelMedium)
                Text(text = "•", style = MaterialTheme.typography.labelMedium)
                Text(text = voiceStateLabel, style = MaterialTheme.typography.labelMedium)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            actions.forEach { item ->
                AssistChip(
                    onClick = { onActionClick(item) },
                    label = { Text(item.label) },
                )
            }
        }
    }
}
