package com.lisa.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lisa.ai.voice.LisaVoiceTransportMode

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
            val label = when {
                isSpeaking -> "Bolna Roko"
                isListening -> "Sun rahi hoon"
                else -> "Mic"
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LisaBottomTab.entries.forEach { tab ->
                FilterChip(
                    selected = tab == activeTab,
                    onClick = { onTabSelect(tab) },
                    label = {
                        Text(
                            text = tab.label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Compact centered status pill shown while listening/speaking. */
@Composable
fun LisaVoiceStatePill(
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    dark: Boolean = false,
) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(
                if (dark) {
                    Color(0x3312243D)
                } else if (active) {
                    Color(0xFFE4EFFF)
                } else {
                    Color.White.copy(alpha = 0.82f)
                },
            )
            .border(
                1.dp,
                if (active) Color(0xFFBBD7FF) else Color(0xFFE3ECFB),
                shape,
            )
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = "⚡", fontSize = 10.sp)
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            color = if (dark) Color(0xFFEAF3FF) else LisaPalette.Ink,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Live / Local voice badge + toggle. Reflects the real transport reported by
 * [com.lisa.ai.voice.LisaLiveVoiceBridge] (never claims "Live" before the WebSocket setup
 * completes). Tapping toggles the user's preference; missing API keys stay on Local voice.
 */
@Composable
fun LisaVoiceTransportBadge(
    transportMode: LisaVoiceTransportMode,
    livePreferred: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val liveActive = transportMode == LisaVoiceTransportMode.GEMINI_LIVE
    val label = when {
        liveActive -> "Voice: Live (Gemini) • tap for Local"
        livePreferred -> "Voice: Local • Gemini Live connecting…"
        else -> "Voice: Local (Prosody TTS) • tap for Live"
    }
    FilterChip(
        selected = livePreferred,
        onClick = onToggle,
        modifier = modifier.fillMaxWidth(),
        label = {
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Text(
                text = if (liveActive) "●" else "○",
                color = if (liveActive) Color(0xFF1B9E5A) else LisaPalette.InkSoft,
                fontSize = 10.sp,
            )
        },
    )
}
