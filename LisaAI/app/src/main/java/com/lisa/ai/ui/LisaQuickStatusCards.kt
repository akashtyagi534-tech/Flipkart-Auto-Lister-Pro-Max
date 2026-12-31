package com.lisa.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

data class LisaQuickActionItem(
    val id: String,
    val label: String,
    val glyph: String,
    val commandText: String,
)

/** Free-mode / Pro banner shown under the top bar. */
@Composable
fun LisaModeBanner(
    bannerLabel: String,
    onActivate: () -> Unit,
    modifier: Modifier = Modifier,
    isPro: Boolean = false,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.82f))
            .border(1.dp, Color(0xFFDCE8FB), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(30.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(Color(0xFFEAF2FF)),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = if (isPro) "⭐" else "🔒", fontSize = 13.sp)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = bannerLabel,
                color = LisaPalette.Ink,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isPro) {
                    "Saare tools khule hain — unlimited baat."
                } else {
                    "Saare tools aur unlimited baat ke liye license activate karo"
                },
                color = LisaPalette.InkSoft,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!isPro) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Activate karo",
                color = LisaPalette.BlueDeep,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onActivate)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/** Quick action pills: Gaane, Padhai, Journal and friends. */
@Composable
fun LisaQuickChipsRow(
    actions: List<LisaQuickActionItem>,
    onActionClick: (LisaQuickActionItem) -> Unit,
    modifier: Modifier = Modifier,
    danceEnabled: Boolean = false,
    onToggleDance: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { item ->
            val shape = RoundedCornerShape(22.dp)
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(Color.White.copy(alpha = 0.9f))
                    .border(1.dp, Color(0xFFE3ECFB), shape)
                    .clickable { onActionClick(item) }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = item.glyph, fontSize = 13.sp, color = LisaPalette.BlueDeep)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = item.label,
                    color = LisaPalette.Ink,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (onToggleDance != null) {
            val shape = RoundedCornerShape(22.dp)
            Row(
                modifier = Modifier
                    .clip(shape)
                    .background(
                        if (danceEnabled) Color(0xFF2F7BFF) else Color.White.copy(alpha = 0.9f),
                    )
                    .border(1.dp, Color(0xFFE3ECFB), shape)
                    .clickable(onClick = onToggleDance)
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = if (danceEnabled) "⏹" else "💃", fontSize = 13.sp)
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (danceEnabled) "Stop Dance" else "Dance",
                    color = if (danceEnabled) Color.White else LisaPalette.Ink,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

/** Three compact status cards: Mausam, Aaj, Mood. */
@Composable
fun LisaStatusCardsRow(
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
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LisaStatusCard(
            title = "Mausam",
            big = weatherTemp,
            sub = "$weatherSub  💧$humidity",
            trailing = "☀",
            accent = Color(0xFFFFF3DD),
            onClick = onWeatherClick,
            modifier = Modifier.weight(1f),
        )
        LisaStatusCard(
            title = "Aaj",
            big = dateDay,
            sub = dateSub,
            trailing = "📅",
            accent = Color(0xFFE8F2FF),
            onClick = onDateClick,
            modifier = Modifier.weight(1f),
        )
        LisaStatusCard(
            title = "Mood",
            big = moodTitle,
            sub = moodSub,
            trailing = "💖",
            accent = Color(0xFFFFEAF1),
            onClick = onMoodClick,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun LisaStatusCard(
    title: String,
    big: String,
    sub: String,
    trailing: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.88f))
            .border(1.dp, Color(0xFFE3ECFB), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = LisaPalette.InkSoft,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp,
            )
            Box(
                modifier = Modifier
                    .width(22.dp)
                    .height(22.dp)
                    .clip(CircleShape)
                    .background(accent),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = trailing, fontSize = 11.sp)
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = big,
            color = LisaPalette.Ink,
            fontSize = 19.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = sub,
            color = LisaPalette.InkSoft,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
