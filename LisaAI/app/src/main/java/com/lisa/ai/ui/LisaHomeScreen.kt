package com.lisa.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lisa.ai.avatar.LisaAvatarEmotionState
import com.lisa.ai.avatar.LisaLipSyncSource
import com.lisa.ai.motion.LisaMotionState

@Composable
fun LisaHomeTopBar(
    onOpenDrawer: () -> Unit,
    onBellClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.9f))
                .border(1.dp, Color(0xFFE3ECFB), CircleShape)
                .clickable(onClick = onOpenDrawer),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "☰", color = LisaPalette.Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = "Lisa",
            color = LisaPalette.Ink,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.9f))
                .border(1.dp, Color(0xFFE3ECFB), CircleShape)
                .clickable(onClick = onBellClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "🔔", fontSize = 16.sp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 9.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(LisaPalette.Pink),
            )
        }
    }
}

@Composable
fun LisaHomeStage(
    greeting: String,
    greetingName: String,
    voiceStateLabel: String,
    voiceActive: Boolean,
    motionState: LisaMotionState,
    orbMode: Boolean,
    onToggleOrbMode: () -> Unit,
    onAvatarTap: () -> Unit,
    onOpenDrawer: () -> Unit,
    onBellClick: () -> Unit,
    bannerLabel: String,
    isPro: Boolean,
    onActivateLicense: () -> Unit,
    energyLabel: String,
    quickActions: List<LisaQuickActionItem>,
    onQuickAction: (LisaQuickActionItem) -> Unit,
    danceEnabled: Boolean,
    onToggleDance: () -> Unit,
    weatherTemp: String,
    weatherSub: String,
    humidity: String,
    dateDay: String,
    dateSub: String,
    moodTitle: String,
    moodSub: String,
    onWeatherClick: () -> Unit,
    onDateClick: () -> Unit,
    onMoodClick: () -> Unit,
    draftText: String,
    isThinking: Boolean,
    onDraftChange: (String) -> Unit,
    onSendText: (String) -> Unit,
    onAttachClick: () -> Unit,
    lastMessage: Pair<String, String>?,
    modifier: Modifier = Modifier,
    lipSyncSource: LisaLipSyncSource = LisaLipSyncSource(),
    emotion: LisaAvatarEmotionState = LisaAvatarEmotionState(),
    socialCompanion: (@Composable () -> Unit)? = null,
) {
    LisaLightBackground(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaHomeTopBar(
                onOpenDrawer = onOpenDrawer,
                onBellClick = onBellClick,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LisaModeBanner(
                    bannerLabel = bannerLabel,
                    onActivate = onActivateLicense,
                    isPro = isPro,
                )

                // Greeting + energy pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$greeting,",
                            color = LisaPalette.InkSoft,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = greetingName,
                            color = LisaPalette.Ink,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        LisaVoiceStatePill(
                            label = energyLabel,
                            active = isPro,
                        )
                        Text(
                            text = voiceStateLabel,
                            color = if (voiceActive) LisaPalette.BlueDeep else LisaPalette.InkSoft,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Companion stage
                LisaAvatarStage(
                    motionState = motionState,
                    orbMode = orbMode,
                    onToggleMode = onToggleOrbMode,
                    onTapAvatar = onAvatarTap,
                    modifier = Modifier.fillMaxWidth(),
                    lipSyncSource = lipSyncSource,
                    emotion = emotion,
                )

                LisaQuickChipsRow(
                    actions = quickActions,
                    onActionClick = onQuickAction,
                    danceEnabled = danceEnabled,
                    onToggleDance = onToggleDance,
                )

                LisaStatusCardsRow(
                    weatherTemp = weatherTemp,
                    weatherSub = weatherSub,
                    humidity = humidity,
                    dateDay = dateDay,
                    dateSub = dateSub,
                    moodTitle = moodTitle,
                    moodSub = moodSub,
                    onWeatherClick = onWeatherClick,
                    onDateClick = onDateClick,
                    onMoodClick = onMoodClick,
                )

                lastMessage?.let { (sender, text) ->
                    LisaLightCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = sender,
                                color = LisaPalette.BlueDeep,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = LisaTextFormatter.cleanBubbleText(text),
                                color = LisaPalette.Ink,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                socialCompanion?.invoke()

                LisaComposerBar(
                    draftText = draftText,
                    isThinking = isThinking,
                    onDraftChange = onDraftChange,
                    onSendText = onSendText,
                    onAttachClick = onAttachClick,
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
fun LisaComposerBar(
    draftText: String,
    isThinking: Boolean,
    onDraftChange: (String) -> Unit,
    onSendText: (String) -> Unit,
    onAttachClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Lisa se kuch bhi poochho...",
) {
    val shape = RoundedCornerShape(28.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.94f))
            .border(1.dp, Color(0xFFE3ECFB), shape)
            .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color(0xFFF1F6FF))
                .clickable(onClick = onAttachClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "📎", fontSize = 15.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        BasicTextField(
            value = draftText,
            onValueChange = onDraftChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = TextStyle(
                color = LisaPalette.Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(LisaPalette.Blue),
            decorationBox = { inner ->
                if (draftText.isEmpty()) {
                    Text(
                        text = if (isThinking) "Lisa soch rahi hai..." else placeholder,
                        color = LisaPalette.InkFaint,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                inner()
            },
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(
                    if (draftText.isNotBlank() && !isThinking) {
                        Brush.verticalGradient(listOf(Color(0xFF5AA6FF), Color(0xFF2F7BFF)))
                    } else {
                        Brush.verticalGradient(listOf(Color(0xFFD9E6FA), Color(0xFFC9DBF6)))
                    },
                )
                .clickable(enabled = draftText.isNotBlank() && !isThinking) {
                    val clean = draftText.trim()
                    if (clean.isNotEmpty()) {
                        onSendText(clean)
                        onDraftChange("")
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "➤",
                color = if (draftText.isNotBlank() && !isThinking) Color.White else Color.White.copy(alpha = 0.8f),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

data class LisaChatBubble(
    val sender: String,
    val text: String,
)

@Composable
fun LisaChatTabContent(
    messages: List<LisaChatBubble>,
    errorText: String?,
    draftText: String,
    isThinking: Boolean,
    onDraftChange: (String) -> Unit,
    onSendText: (String) -> Unit,
    onAttachClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LisaLightBackground(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaScreenHeader(title = "Chat")
            if (messages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    LisaChatEmptyState()
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    errorText?.takeIf { it.isNotBlank() }?.let { err ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFFFFE8EC))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = err,
                                color = Color(0xFF9B1C35),
                                fontSize = 12.sp,
                            )
                        }
                    }
                    messages.forEach { bubble ->
                        val isUser = bubble.sender == "You"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                        ) {
                            Column(
                                modifier = Modifier
                                    .widthIn(max = 300.dp)
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = 18.dp,
                                            topEnd = 18.dp,
                                            bottomStart = if (isUser) 18.dp else 6.dp,
                                            bottomEnd = if (isUser) 6.dp else 18.dp,
                                        ),
                                    )
                                    .background(
                                        if (isUser) {
                                            Brush.verticalGradient(listOf(Color(0xFF5AA6FF), Color(0xFF2F7BFF)))
                                        } else {
                                            Brush.verticalGradient(listOf(Color.White, Color(0xFFF7FAFF)))
                                        },
                                    )
                                    .padding(horizontal = 13.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = bubble.sender,
                                    color = if (isUser) Color.White.copy(alpha = 0.8f) else LisaPalette.InkFaint,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = LisaTextFormatter.cleanBubbleText(bubble.text),
                                    color = if (isUser) Color.White else LisaPalette.Ink,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                LisaComposerBar(
                    draftText = draftText,
                    isThinking = isThinking,
                    onDraftChange = onDraftChange,
                    onSendText = onSendText,
                    onAttachClick = onAttachClick,
                )
            }
        }
    }
}
