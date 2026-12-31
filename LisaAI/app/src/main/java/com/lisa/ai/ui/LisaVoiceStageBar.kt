package com.lisa.ai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

enum class LisaBottomTab(val label: String) {
    HOME("Home"),
    SCAN("Scan"),
    YOUTUBE("YouTube"),
    CHAT("Chat"),
}

@Composable
fun LisaVoiceStageBar(
    isListening: Boolean,
    isSpeaking: Boolean,
    activeTab: LisaBottomTab,
    onMicClick: () -> Unit,
    onInterruptClick: () -> Unit,
    onTabSelect: (LisaBottomTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = if (isSpeaking) onInterruptClick else onMicClick,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
        ) {
            val text = when {
                isSpeaking -> "Bolna Roko (Interrupt)"
                isListening -> "Sun rahi hoon... Tap to Stop"
                else -> "Mic se baat karo"
            }
            Text(text = text, style = MaterialTheme.typography.titleMedium)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LisaBottomTab.entries.forEach { tab ->
                FilterChip(
                    selected = tab == activeTab,
                    onClick = { onTabSelect(tab) },
                    label = { Text(tab.label) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
