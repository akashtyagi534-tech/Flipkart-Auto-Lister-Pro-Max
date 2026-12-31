package com.lisa.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lisa.ai.companion.LisaSocialDraft
import com.lisa.ai.companion.SocialChannel

/**
 * Home-screen social companion card:
 * - channel badges for WhatsApp / Instagram / Telegram / Facebook (+ SMS when active)
 * - Notification Access button when the listener permission is off
 * - latest incoming message with Lisa's suggested reply; sending always asks for
 *   confirmation first (handled by MainActivity), and fallback opens the app with the
 *   draft copied to the clipboard instead of auto-sending anything.
 */
@Composable
fun LisaSocialCompanionCard(
    draft: LisaSocialDraft?,
    notificationAccessGranted: Boolean,
    onOpenNotificationAccess: () -> Unit,
    onRequestSend: (LisaSocialDraft) -> Unit,
    onOpenApp: (LisaSocialDraft) -> Unit,
    onDismissDraft: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.94f))
            .border(1.dp, Color(0xFFE3ECFB), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Social Companion",
                color = LisaPalette.Ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (notificationAccessGranted) {
                Text(
                    text = "Access ON",
                    color = Color(0xFF1B9E5A),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                TextButton(
                    onClick = onOpenNotificationAccess,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = "Notification Access kholo",
                        color = LisaPalette.BlueDeep,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SocialChannel.badgeChannels().forEach { channel ->
                LisaSocialChannelBadge(
                    channel = channel,
                    active = draft?.channel == channel,
                )
            }
            if (draft?.channel == SocialChannel.PHONE_SMS) {
                LisaSocialChannelBadge(channel = SocialChannel.PHONE_SMS, active = true)
            }
        }

        if (!notificationAccessGranted) {
            Text(
                text = "Notification access ON karo, phir WhatsApp / Insta / Telegram / FB ke naye messages ke reply drafts yahan dikhenge. Lisa bina confirmation kuch send nahi karti.",
                color = LisaPalette.InkSoft,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
            return@Column
        }

        if (draft == null) {
            Text(
                text = "Naya message aate hi yahan Lisa ka reply draft dikhega — bhejne se pehle aapki confirmation lagegi.",
                color = LisaPalette.InkSoft,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
            return@Column
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${draft.sender} • ${draft.channel.label}",
                color = LisaPalette.BlueDeep,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = LisaSocialCompanionFormat.ageLabel(draft.receivedAtMs),
                color = LisaPalette.InkFaint,
                fontSize = 10.sp,
            )
        }
        Text(
            text = draft.incomingBody,
            color = LisaPalette.Ink,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (draft.canSuggestReply) {
            Text(
                text = "Lisa ka draft: \"${draft.suggestedReply}\"",
                color = LisaPalette.InkSoft,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { onRequestSend(draft) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                ) {
                    Text("Reply bhejo", fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onOpenApp(draft) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                ) {
                    Text("App kholo", fontSize = 12.sp, maxLines = 1)
                }
                TextButton(
                    onClick = { onDismissDraft(draft.id) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("Hatao", color = LisaPalette.InkSoft, fontSize = 12.sp, maxLines = 1)
                }
            }
        } else {
            Text(
                text = "Ye message sensitive lag raha hai (OTP / paisa / link) — Lisa auto-draft nahi degi. App kholo aur khud reply karo.",
                color = Color(0xFFB45309),
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = { onOpenApp(draft) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                ) {
                    Text("App kholo", fontSize = 12.sp, maxLines = 1)
                }
                TextButton(
                    onClick = { onDismissDraft(draft.id) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text("Hatao", color = LisaPalette.InkSoft, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LisaSocialChannelBadge(
    channel: SocialChannel,
    active: Boolean,
) {
    val color = when (channel) {
        SocialChannel.WHATSAPP -> Color(0xFF25D366)
        SocialChannel.INSTAGRAM -> Color(0xFFE1306C)
        SocialChannel.TELEGRAM -> Color(0xFF229ED9)
        SocialChannel.FACEBOOK -> Color(0xFF1877F2)
        SocialChannel.PHONE_SMS -> Color(0xFF2E8B57)
        SocialChannel.OTHER -> LisaPalette.InkSoft
    }
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (active) color.copy(alpha = 0.16f) else Color(0xFFF3F7FD))
            .border(1.dp, if (active) color.copy(alpha = 0.6f) else Color(0xFFE3ECFB), shape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (active) color else color.copy(alpha = 0.35f)),
        )
        Text(
            text = channel.label,
            color = if (active) LisaPalette.Ink else LisaPalette.InkSoft,
            fontSize = 10.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** Pure time label helper kept tiny and side-effect free for easy testing. */
object LisaSocialCompanionFormat {
    fun ageLabel(receivedAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val ageMs = (nowMs - receivedAtMs).coerceAtLeast(0L)
        val minutes = ageMs / 60_000L
        return when {
            minutes < 1L -> "abhi"
            minutes < 60L -> "${minutes}m"
            else -> "${minutes / 60L}h"
        }
    }
}
