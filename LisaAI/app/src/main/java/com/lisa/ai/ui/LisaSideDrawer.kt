package com.lisa.ai.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.lisa.ai.BuildConfig

enum class LisaDrawerSection(val title: String) {
    TOP(""),
    WORK("KAAM-KAAJ"),
    SYSTEM("SYSTEM"),
    MORE("AUR"),
}

enum class LisaDrawerAction(
    val label: String,
    val glyph: String,
    val section: LisaDrawerSection,
    val subtitle: String = "",
) {
    // Top
    HOME("Home", "🏠", LisaDrawerSection.TOP),
    LISA_HOME("Lisa Home", "✦", LisaDrawerSection.TOP),
    PERSONA("Persona", "🎭", LisaDrawerSection.TOP),

    // KAAM-KAAJ
    MARKETS("Markets", "📈", LisaDrawerSection.WORK),
    MARKETPLACE("Marketplace", "🛍", LisaDrawerSection.WORK),
    MARKETING("Marketing", "📣", LisaDrawerSection.WORK),
    DOCUMENTS("Documents", "📄", LisaDrawerSection.WORK),
    MERI_PHOTOS("Meri photos", "🖼", LisaDrawerSection.WORK),
    STUDY_MODE("Study Mode", "📚", LisaDrawerSection.WORK),
    WEBSITE_CODING("Website / Coding", "💻", LisaDrawerSection.WORK),
    TERMINAL("Terminal", "⌘", LisaDrawerSection.WORK),
    GAMES("Games with Lisa", "🎮", LisaDrawerSection.WORK),
    BROWSER("Browser", "🌐", LisaDrawerSection.WORK),
    ACCESSIBILITY("Accessibility", "♿", LisaDrawerSection.WORK),

    // SYSTEM
    SETTINGS("Settings", "⚙", LisaDrawerSection.SYSTEM),
    LISA_RULES("Lisa ke rules", "📜", LisaDrawerSection.SYSTEM),
    PC_PHONE("PC ⇄ Phone", "🔗", LisaDrawerSection.SYSTEM),

    // AUR
    PRIVACY_POLICY("Privacy Policy", "🛡", LisaDrawerSection.MORE),
    ABOUT("About", "ℹ", LisaDrawerSection.MORE),
    UPGRADE("Upgrade", "⭐", LisaDrawerSection.MORE),
    NOTIFICATIONS("Notifications", "🔔", LisaDrawerSection.MORE),
}

@Composable
fun LisaSideDrawerContent(
    selected: LisaDrawerAction = LisaDrawerAction.HOME,
    onSelect: (LisaDrawerAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            LisaDrawerAction.entries
        } else {
            LisaDrawerAction.entries.filter { action ->
                action.label.lowercase().contains(q) ||
                    action.section.title.lowercase().contains(q)
            }
        }
    }

    ModalDrawerSheet(
        modifier = modifier,
        drawerShape = RoundedCornerShape(topEnd = 30.dp, bottomEnd = 30.dp),
        drawerContainerColor = Color(0xFFF3F7FF),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 22.dp, bottom = 14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF5AA6FF), Color(0xFF2460D6)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "L",
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Lisa",
                        color = LisaPalette.Ink,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "by Lisa AI",
                        color = LisaPalette.InkSoft,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))

            // Search
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("🔍", fontSize = 13.sp)
                Spacer(modifier = Modifier.width(8.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = TextStyle(
                        color = LisaPalette.Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    cursorBrush = SolidColor(LisaPalette.Blue),
                    decorationBox = { inner ->
                        if (query.isEmpty()) {
                            Text(
                                text = "Settings me dhundo",
                                color = LisaPalette.InkFaint,
                                fontSize = 14.sp,
                            )
                        }
                        inner()
                    },
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                LisaDrawerSection.entries.forEach { section ->
                    val items = filtered.filter { it.section == section }
                    if (items.isEmpty()) return@forEach
                    if (section != LisaDrawerSection.TOP) {
                        LisaSectionLabel(section.title)
                    }
                    items.forEach { action ->
                        LisaDrawerRow(
                            action = action,
                            selected = action == selected,
                            onClick = {
                                query = ""
                                onSelect(action)
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "v${BuildConfig.VERSION_NAME} • Lisa AI",
                color = LisaPalette.InkFaint,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

@Composable
private fun LisaDrawerRow(
    action: LisaDrawerAction,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        shape = shape,
        color = if (selected) Color(0xFFE4EFFF) else Color.White.copy(alpha = 0.92f),
        shadowElevation = if (selected) 0.dp else 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE9F1FF)),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = action.glyph, fontSize = 14.sp, color = LisaPalette.Blue)
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = action.label,
                color = if (selected) LisaPalette.BlueDeep else LisaPalette.Ink,
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (action == LisaDrawerAction.MARKETING) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(LisaPalette.Amber),
                )
            }
        }
    }
}
