package com.lisa.ai.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lisa.ai.memory.LisaMemoryEntry
import java.util.Locale

// ---------------------------------------------------------------------------
// Shared pieces
// ---------------------------------------------------------------------------

@Composable
fun LisaLightBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(LisaPalette.BgTop, LisaPalette.BgMid, LisaPalette.BgBottom),
                ),
            ),
    ) {
        content()
    }
}

@Composable
fun LisaScreenHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    showBell: Boolean = false,
    onBellClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.9f))
                    .border(1.dp, Color(0xFFE3ECFB), CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "←", color = LisaPalette.Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.width(12.dp))
        }
        Text(
            text = title,
            color = LisaPalette.Ink,
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f),
        )
        if (showBell) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.9f))
                    .border(1.dp, Color(0xFFE3ECFB), CircleShape)
                    .clickable { onBellClick?.invoke() },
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
}

// ---------------------------------------------------------------------------
// Accessibility help screen
// ---------------------------------------------------------------------------

@Composable
fun LisaAccessibilityHelpScreen(
    onBack: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var paymentAutoDisable by rememberSaveable { mutableStateOf(true) }
    var shortcutExpanded by rememberSaveable { mutableStateOf(true) }
    var fixExpanded by rememberSaveable { mutableStateOf(false) }
    var copyNotice by remember { mutableStateOf<String?>(null) }
    val adbCommand = "adb shell pm grant com.lisa.ai android.permission.WRITE_SECURE_SETTINGS"

    LisaLightBackground(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaScreenHeader(
                title = "Accessibility",
                onBack = onBack,
                showBell = true,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Status card
                LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LisaGlyphBadge(glyph = "♿", size = 36.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Accessibility band hai",
                                color = LisaPalette.Ink,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = "Lisa baat kar sakti hai, par ON hone tak dusre apps me tap ya padh nahi sakti.",
                            color = LisaPalette.InkSoft,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        LisaPillButton(
                            text = "ON karo",
                            onClick = onOpenAccessibilitySettings,
                            height = 46.dp,
                        )
                        Text(
                            text = "Jo screen khulegi usme: Lisa pe tap karo, switch ON karo, phir Allow dabao.",
                            color = LisaPalette.InkFaint,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }

                LisaSectionLabel("PAYMENT APPS")
                LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Payment app khulte hi accessibility band karo",
                                color = LisaPalette.Ink,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = paymentAutoDisable,
                                onCheckedChange = { paymentAutoDisable = it },
                            )
                        }
                        Text(
                            text = "PhonePe, Paytm, Google Pay ya bank app khulte hi Lisa apni accessibility khud band kar degi, taaki wo app chale. Notification aur Home pe batayegi kyu.",
                            color = LisaPalette.InkSoft,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }

                LisaSectionLabel("VOLUME BUTTON SHORTCUT")
                LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { shortcutExpanded = !shortcutExpanded },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Dono volume button 3 second saath dabao",
                                color = LisaPalette.Ink,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (shortcutExpanded) "⌃" else "⌄",
                                color = LisaPalette.BlueDeep,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = "Accessibility ON/OFF karne ka shortcut — dono volume keys ek saath 3 second hold karo.",
                            color = LisaPalette.InkSoft,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        )
                        if (shortcutExpanded) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LisaShortcutStepCard(
                                    step = "1",
                                    title = "Accessibility",
                                    lines = listOf("Settings", "Accessibility", "Downloaded apps"),
                                    highlight = "Downloaded apps",
                                )
                                LisaShortcutStepCard(
                                    step = "2",
                                    title = "Downloaded apps",
                                    lines = listOf("Lisa", "Tap karo"),
                                    highlight = "Lisa",
                                )
                                LisaShortcutStepCard(
                                    step = "3",
                                    title = "Lisa shortcut ON",
                                    lines = listOf("Hold volume keys", "ON karo"),
                                    highlight = "ON",
                                )
                                LisaShortcutStepCard(
                                    step = "4",
                                    title = "volume 3 sec",
                                    lines = listOf("Dono volume", "keys hold karo"),
                                    highlight = "3 sec",
                                )
                                LisaShortcutStepCard(
                                    step = "5",
                                    title = "3s",
                                    lines = listOf("Shortcut ready", "Tap to toggle"),
                                    highlight = "3s",
                                )
                            }
                            Text(
                                text = "OPPO / realme (ColorOS): Settings → Additional settings → Accessibility → Downloaded apps → Lisa.\n" +
                                    "Vivo / iQOO (OriginOS/Funtouch): Settings → Shortcuts & accessibility → Accessibility → Downloaded apps → Lisa.\n" +
                                    "Samsung (One UI): Settings → Accessibility → Installed apps → Lisa.",
                                color = LisaPalette.InkSoft,
                                fontSize = 11.5.sp,
                                lineHeight = 17.sp,
                            )
                            Text(
                                text = "Ye shortcut Lisa khud set nahi kar sakti: Android ise sirf aapke haath se ON karne deta hai.",
                                color = LisaPalette.InkFaint,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LisaSoftButton(
                                    text = "Accessibility settings kholo",
                                    onClick = onOpenAccessibilitySettings,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Text(
                                text = "Wahan: Lisa → Lisa shortcut → Hold volume keys",
                                color = LisaPalette.InkFaint,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                LisaSectionLabel("BAAR BAAR BAND HO RAHI HAI?")
                LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Notification ke \"Active apps\" me Lisa ke liye Stop mat dabao — warna Android use band kar dega. Neeche wale steps follow karo.",
                            color = LisaPalette.InkSoft,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        )
                        LisaHelpRow(
                            title = "Battery: Lisa ko optimise mat karo",
                            subtitle = "Taaki phone use background me band na kare",
                            onClick = onOpenBatterySettings,
                        )
                        LisaHelpRow(
                            title = "Autostart",
                            subtitle = "Xiaomi, Oppo, realme, vivo, Infinix ki apni list hoti hai",
                            onClick = { openAutostartSettings(context) },
                        )
                        LisaHelpRow(
                            title = "Switch grey dikh raha hai?",
                            subtitle = "App info → ⋮ (upar right) → Allow restricted settings, phir dobara try karo",
                            onClick = onOpenAppDetails,
                        )
                    }
                }

                LisaSectionLabel("ONE-TAP FIX (ADVANCED)")
                LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { fixExpanded = !fixExpanded },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Computer / ADB se permission do",
                                color = LisaPalette.Ink,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (fixExpanded) "⌃" else "⌄",
                                color = LisaPalette.BlueDeep,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (fixExpanded) {
                            Text(
                                text = "Ye command computer se ADB par chalti hai. Lisa khud root ya adb command nahi chalati — aapko khud copy karke computer par chalani hogi.",
                                color = LisaPalette.InkSoft,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                            Text(
                                text = adbCommand,
                                color = LisaPalette.Ink,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF0E1E35))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LisaSoftButton(
                                    text = "Command copy karo",
                                    onClick = {
                                        clipboard.setText(androidx.compose.ui.text.AnnotatedString(adbCommand))
                                        copyNotice = "Command copy ho gayi. Computer par ADB se chalao."
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                LisaSoftButton(
                                    text = "Root se do",
                                    onClick = {
                                        copyNotice = "Root wala step aapke phone ki security settings par depend karta hai — Lisa khud root command nahi chalati."
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            copyNotice?.let {
                                Text(
                                    text = it,
                                    color = LisaPalette.BlueDeep,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                )
                            }
                        } else {
                            Text(
                                text = "WRITE_SECURE_SETTINGS grant karne ka ADB command dekhne ke liye tap karo.",
                                color = LisaPalette.InkSoft,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LisaShortcutStepCard(
    step: String,
    title: String,
    lines: List<String>,
    highlight: String,
) {
    Column(
        modifier = Modifier
            .width(118.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF0E1E35))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(LisaPalette.Gold),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = step, color = Color(0xFF1B2559), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = title,
                color = Color(0xFFEAF3FF),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        lines.forEach { line ->
            Text(
                text = line,
                color = if (line == highlight) Color(0xFF8FC2FF) else Color(0xFF9DB3CF),
                fontSize = 10.sp,
                fontWeight = if (line == highlight) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LisaHelpRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF4F8FF))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = LisaPalette.Ink,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                color = LisaPalette.InkSoft,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
            )
        }
        Text(text = "›", color = LisaPalette.BlueDeep, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun LisaSoftButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(Color(0xFFEAF2FF))
            .border(1.dp, Color(0xFFCFE0FC), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = LisaPalette.BlueDeep,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

private fun openAutostartSettings(context: Context) {
    val candidates = listOf(
        "com.miui.securitycenter",
        "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity",
        "com.oplus.battery",
        "com.coloros.safecenter",
        "com.vivo.permissionmanager",
        "com.iqoo.secure",
        "com.transsion.phonemaster",
    )
    val intents = candidates.map { candidate ->
        if (candidate.contains('/')) {
            Intent().setClassName(candidate.substringBefore('/'), candidate.substringAfter('/'))
        } else {
            context.packageManager.getLaunchIntentForPackage(candidate)
        }
    }.filterNotNull()
    for (intent in intents) {
        val ok = runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (ok) return
    }
    runCatching {
        context.startActivity(
            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

// ---------------------------------------------------------------------------
// Yaadein (memory) screen
// ---------------------------------------------------------------------------

data class LisaLearnedTask(
    val id: String,
    val title: String,
    val meta: String,
    val prompt: String,
)

val lisaLearnedTasks = listOf(
    LisaLearnedTask("gemini-ask", "gemini se poochho", "8 steps · sawaal · built-in", "Gemini se ye sawaal poochho"),
    LisaLearnedTask("chatgpt-ask", "chatgpt se poochho", "8 steps · sawaal · built-in", "ChatGPT se ye sawaal poochho"),
    LisaLearnedTask("gemini-video", "gemini video", "16 steps · video prompt", "Gemini ke liye ek video prompt banao"),
    LisaLearnedTask("gemini-image", "gemini image", "17 steps · image prompt", "Gemini ke liye ek image prompt banao"),
    LisaLearnedTask("chatgpt-image", "chatgpt image", "14 steps · image prompt", "ChatGPT ke liye ek image prompt banao"),
)

@Composable
fun LisaYaadeinScreen(
    entries: List<LisaMemoryEntry>,
    autoSaveMemories: Boolean,
    notice: String?,
    onToggleAutoSave: (Boolean) -> Unit,
    onRunTask: (LisaLearnedTask) -> Unit,
    onDeleteEntry: (String) -> Unit,
    onBackupRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LisaLightBackground(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaScreenHeader(title = "Yaadein")
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LisaSectionLabel("MERE BAARE ME")
                LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val aboutMe = entries.filter { it.category == "Yaadein" }
                        if (aboutMe.isEmpty()) {
                            Text(
                                text = "Abhi khaali hai. Apni details batao ya resume bhejo — main yaad rakhungi.",
                                color = LisaPalette.InkSoft,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                            )
                        } else {
                            aboutMe.take(4).forEach { entry ->
                                LisaMemoryRow(entry = entry, onDelete = onDeleteEntry)
                            }
                        }
                    }
                }

                LisaSectionLabel("SIKHE HUE TASKS")
                lisaLearnedTasks.forEach { task ->
                    LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = task.title,
                                    color = LisaPalette.Ink,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = task.meta,
                                    color = LisaPalette.InkSoft,
                                    fontSize = 11.5.sp,
                                )
                            }
                            Text(
                                text = "▸ Chalao",
                                color = LisaPalette.BlueDeep,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onRunTask(task) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }

                LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Baat ke baad khud yaad rakhe",
                                color = LisaPalette.Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Har baat khatam hone par kaam ki baatein khud save karti hai",
                                color = LisaPalette.InkSoft,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            )
                        }
                        Switch(
                            checked = autoSaveMemories,
                            onCheckedChange = onToggleAutoSave,
                        )
                    }
                }

                LisaLightCard(modifier = Modifier.fillMaxWidth(), onClick = onBackupRestore) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Backup & restore",
                                color = LisaPalette.Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "Apne yaadein aur chats doosre phone pe le jao",
                                color = LisaPalette.InkSoft,
                                fontSize = 11.5.sp,
                            )
                        }
                        Text(text = "›", color = LisaPalette.BlueDeep, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                }

                if (entries.any { it.category != "Yaadein" }) {
                    LisaSectionLabel("JOURNAL")
                    entries.filter { it.category != "Yaadein" }.take(4).forEach { entry ->
                        LisaMemoryRow(entry = entry, onDelete = onDeleteEntry)
                    }
                }

                notice?.let {
                    Text(
                        text = it,
                        color = LisaPalette.BlueDeep,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun LisaMemoryRow(
    entry: LisaMemoryEntry,
    onDelete: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF4F8FF))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.text,
                color = LisaPalette.Ink,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
            Text(
                text = entry.category,
                color = LisaPalette.InkFaint,
                fontSize = 10.5.sp,
            )
        }
        Text(
            text = "Hatao",
            color = LisaPalette.Pink,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable { onDelete(entry.id) }
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Scanner (Lisa Vision) screen
// ---------------------------------------------------------------------------

@Composable
fun LisaScannerScreen(
    onBack: () -> Unit,
    onShutter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var recording by rememberSaveable { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf<String?>(null) }
    LisaLightBackground(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaScreenHeader(title = "Scanner", onBack = onBack)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF081321), Color(0xFF050B14), Color(0xFF0A1A2E)),
                            ),
                        )
                        .border(1.dp, Color(0xFF233F60), RoundedCornerShape(28.dp)),
                ) {
                    // Top overlay
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (recording) LisaPalette.Pink else LisaPalette.Gold),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "LISA VISION",
                                color = Color(0xFFEAF3FF),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp,
                            )
                        }
                        Text(
                            text = "BACK CAM",
                            color = Color(0xFF9DB3CF),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.2.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x33FFFFFF))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = if (recording) "● REC — Lisa dekh rahi hai" else "> STANDBY — session shuru karo, Lisa ko aankhein do",
                            color = Color(0xFF9DB3CF),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 18.dp),
                        )
                        Canvas(modifier = Modifier.size(190.dp)) {
                            val c = center
                            val r = size.minDimension * 0.44f
                            val ringColor = if (recording) Color(0xFFFFC56B) else Color(0xFF4DA6FF)
                            drawCircle(
                                color = Color(0xFF4DA6FF).copy(alpha = 0.14f),
                                radius = r * 1.1f,
                                center = c,
                            )
                            drawCircle(
                                color = ringColor.copy(alpha = 0.85f),
                                radius = r,
                                center = c,
                                style = Stroke(width = 2.2.dp.toPx()),
                            )
                            // Dashed inner reticle arcs.
                            repeat(4) { index ->
                                drawArc(
                                    color = Color(0xFFC6E4FF).copy(alpha = 0.7f),
                                    startAngle = index * 90f + 18f,
                                    sweepAngle = 54f,
                                    useCenter = false,
                                    topLeft = Offset(c.x - r * 0.72f, c.y - r * 0.72f),
                                    size = androidx.compose.ui.geometry.Size(r * 1.44f, r * 1.44f),
                                    style = Stroke(width = 1.4.dp.toPx()),
                                )
                            }
                            // Corner ticks.
                            val tick = r * 0.24f
                            listOf(
                                Offset(c.x - r, c.y - r) to Offset(tick, tick),
                                Offset(c.x + r, c.y - r) to Offset(-tick, tick),
                                Offset(c.x - r, c.y + r) to Offset(tick, -tick),
                                Offset(c.x + r, c.y + r) to Offset(-tick, -tick),
                            ).forEach { (start, delta) ->
                                drawLine(
                                    color = Color(0xFF7DB8FF),
                                    start = start,
                                    end = Offset(start.x + delta.x, start.y),
                                    strokeWidth = 3.dp.toPx(),
                                )
                                drawLine(
                                    color = Color(0xFF7DB8FF),
                                    start = start,
                                    end = Offset(start.x, start.y + delta.y),
                                    strokeWidth = 3.dp.toPx(),
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = "FRM 004118",
                                color = Color(0xFF6F8FB4),
                                fontSize = 10.sp,
                                letterSpacing = 1.sp,
                            )
                            Text(
                                text = "SIG 26",
                                color = Color(0xFF6F8FB4),
                                fontSize = 10.sp,
                                letterSpacing = 1.sp,
                            )
                        }
                        Text(
                            text = "AI-FEED OFFLINE",
                            color = Color(0xFF6F8FB4),
                            fontSize = 9.5.sp,
                            letterSpacing = 1.4.sp,
                        )
                    }
                }

                // Controls
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = Color.White.copy(alpha = 0.94f),
                    shadowElevation = 8.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { notice = "Camera flip Lisa Vision me jald aayega." }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(text = "⟲", fontSize = 20.sp, color = LisaPalette.Ink)
                            Text(text = "FLIP", fontSize = 9.5.sp, color = LisaPalette.InkSoft, fontWeight = FontWeight.Bold)
                        }
                        Box(
                            modifier = Modifier
                                .size(66.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(4.dp, Color(0xFFBBD7FF), CircleShape)
                                .clickable(onClick = onShutter),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color(0xFF5AA6FF), Color(0xFF2F7BFF)),
                                        ),
                                    ),
                            )
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { recording = !recording }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = if (recording) "⏹" else "●",
                                fontSize = 18.sp,
                                color = if (recording) LisaPalette.Pink else LisaPalette.Ink,
                            )
                            Text(
                                text = if (recording) "STOP" else "REC",
                                fontSize = 9.5.sp,
                                color = if (recording) LisaPalette.Pink else LisaPalette.InkSoft,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                notice?.let {
                    Text(
                        text = it,
                        color = LisaPalette.InkSoft,
                        fontSize = 11.5.sp,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Chat empty state (shown in the Chat tab before any message exists)
// ---------------------------------------------------------------------------

@Composable
fun LisaChatEmptyState(
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 26.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.9f))
                .border(1.dp, Color(0xFFE3ECFB), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "💬", fontSize = 28.sp)
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Lisa se kuch bhi poochho — text likho, ya image / PDF / .md file bhejo.",
            color = LisaPalette.InkSoft,
            fontSize = 13.5.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
    }
}

// ---------------------------------------------------------------------------
// Locked feature (license-gated) screen, e.g. Marketing
// ---------------------------------------------------------------------------

@Composable
fun LisaLockedFeatureScreen(
    title: String,
    message: String,
    onBack: () -> Unit,
    onActivateLicense: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LisaLightBackground(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaScreenHeader(title = title, onBack = onBack)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                LisaLightCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEAF2FF)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = "🔒", fontSize = 24.sp)
                        }
                        Text(
                            text = "$title — locked hai",
                            color = LisaPalette.Ink,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = message,
                            color = LisaPalette.InkSoft,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        LisaPillButton(
                            text = "License activate karo",
                            onClick = onActivateLicense,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Lisa Pro unlock full screen (also reachable from drawer Upgrade)
// ---------------------------------------------------------------------------

@Composable
fun LisaProUnlockScreen(
    store: LisaLicenseStore,
    onBack: () -> Unit,
    onActivated: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var keyDraft by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val isPro = remember { store.isPro() }

    LisaLightBackground(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaScreenHeader(title = "License", onBack = onBack)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFFFFD7E3), Color(0xFFFFB6CB)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "❤", color = LisaPalette.Pink, fontSize = 28.sp)
                    }
                    Text(
                        text = if (isPro) "Lisa Pro active hai" else "Lisa Pro unlock karo",
                        color = LisaPalette.Ink,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = if (isPro) {
                            "Saare tools, unlimited baat aur naye characters khule hain. Enjoy!"
                        } else {
                            "Free mode me kuch minutes bas hote hain. Saare tools, unlimited baat aur naye characters ke liye license activate karo — ek baar ka payment, phir hamesha ke liye."
                        },
                        color = LisaPalette.InkSoft,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "LISA-XXXX-XXXX-XXXX",
                            color = LisaPalette.InkFaint,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        BasicTextField(
                            value = keyDraft,
                            onValueChange = {
                                keyDraft = it.uppercase(Locale.US)
                                error = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            textStyle = TextStyle(
                                color = LisaPalette.Ink,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp,
                            ),
                            cursorBrush = SolidColor(LisaPalette.Blue),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            decorationBox = { inner ->
                                if (keyDraft.isEmpty()) {
                                    Text(
                                        text = "LISA-XXXX-XXXX-XXXX",
                                        color = LisaPalette.InkFaint,
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.8.sp,
                                    )
                                }
                                inner()
                            },
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(LisaPalette.Line),
                        )
                        error?.let {
                            Text(text = it, color = Color(0xFFD9304F), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        notice?.let {
                            Text(text = it, color = LisaPalette.BlueDeep, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                }

                LisaPillButton(
                    text = "Activate karo",
                    onClick = {
                        if (store.activate(keyDraft)) {
                            error = null
                            notice = "License activate ho gaya. Ab unlimited baat aur saare tools khule hain."
                            onActivated()
                        } else {
                            error = "Key sahi nahi hai. Format: LISA-XXXX-XXXX-XXXX"
                        }
                    },
                )

                LisaSoftButton(
                    text = "License kharido — Lisa AI store",
                    onClick = {
                        notice = "License lene ke liye support se baat karo. Payment ke baad key milegi — format LISA-XXXX-XXXX-XXXX."
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = "Ek license = ek phone. Phone badalne par purani license key ke liye support se baat karo.",
                    color = LisaPalette.InkFaint,
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Simple info screen used for Settings / Lisa ke rules / Privacy / About / Notifications
// ---------------------------------------------------------------------------

@Composable
fun LisaInfoScreen(
    title: String,
    paragraphs: List<String>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    footerAction: Pair<String, () -> Unit>? = null,
) {
    LisaLightBackground(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            LisaScreenHeader(title = title, onBack = onBack)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                paragraphs.forEachIndexed { index, text ->
                    LisaLightCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (paragraphs.size > 1) {
                                Text(
                                    text = "0${index + 1}",
                                    color = LisaPalette.BlueDeep,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                )
                            }
                            Text(
                                text = text,
                                color = LisaPalette.Ink,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                            )
                        }
                    }
                }
                footerAction?.let { (label, onClick) ->
                    LisaPillButton(text = label, onClick = onClick)
                }
            }
        }
    }
}
