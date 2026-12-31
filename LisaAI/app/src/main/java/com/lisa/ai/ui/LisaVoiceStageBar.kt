package com.lisa.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class LisaBottomTab(val label: String, val glyph: String) {
    HOME("Home", "🏠"),
    SCAN("Scan", "◎"),
    YAADEIN("Yaadein", "🧠"),
    CHAT("Chat", "💬"),
}

/**
 * 5-slot bottom bar: Home, Scan, center mic/interrupt button, Yaadein, Chat.
 */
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
    val shape = RoundedCornerShape(30.dp)
    Surface(
        shape = shape,
        color = Color.White.copy(alpha = 0.94f),
        shadowElevation = 10.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LisaBottomTabItem(
                tab = LisaBottomTab.HOME,
                active = activeTab == LisaBottomTab.HOME,
                onClick = { onTabSelect(LisaBottomTab.HOME) },
                modifier = Modifier.weight(1f),
            )
            LisaBottomTabItem(
                tab = LisaBottomTab.SCAN,
                active = activeTab == LisaBottomTab.SCAN,
                onClick = { onTabSelect(LisaBottomTab.SCAN) },
                modifier = Modifier.weight(1f),
            )

            // Center mic / interrupt button
            Box(
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF5AA6FF), Color(0xFF2F7BFF)),
                        ),
                    )
                    .border(3.dp, Color.White, CircleShape)
                    .clickable(onClick = if (isSpeaking) onInterruptClick else onMicClick),
                contentAlignment = Alignment.Center,
            ) {
                if (isSpeaking) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.White),
                    )
                } else {
                    Text(
                        text = if (isListening) "◉" else "🎙",
                        color = Color.White,
                        fontSize = if (isListening) 20.sp else 22.sp,
                    )
                }
            }

            LisaBottomTabItem(
                tab = LisaBottomTab.YAADEIN,
                active = activeTab == LisaBottomTab.YAADEIN,
                onClick = { onTabSelect(LisaBottomTab.YAADEIN) },
                modifier = Modifier.weight(1f),
            )
            LisaBottomTabItem(
                tab = LisaBottomTab.CHAT,
                active = activeTab == LisaBottomTab.CHAT,
                onClick = { onTabSelect(LisaBottomTab.CHAT) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LisaBottomTabItem(
    tab: LisaBottomTab,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(if (active) Color(0xFFE4EFFF) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = tab.glyph,
            fontSize = 16.sp,
            color = if (active) LisaPalette.BlueDeep else LisaPalette.InkSoft,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = tab.label,
            color = if (active) LisaPalette.BlueDeep else LisaPalette.InkSoft,
            fontSize = 10.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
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
        )
    }
}
