package com.lisa.ai.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------
// Onboarding persistence + pure validators
// ---------------------------------------------------------------------------

enum class LisaOnboardingStage {
    Splash,
    ApiKey,
    CorePermissions,
    SystemPermissions,
    Home,
}

class LisaOnboardingStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "lisa_onboarding_v1",
        Context.MODE_PRIVATE,
    )

    fun isCompleted(): Boolean = prefs.getBoolean(KEY_COMPLETED, false)

    fun markCompleted() {
        prefs.edit().putBoolean(KEY_COMPLETED, true).apply()
    }

    fun reset() {
        prefs.edit().putBoolean(KEY_COMPLETED, false).apply()
    }

    fun avatarMode(): String = prefs.getString(KEY_AVATAR_MODE, AVATAR_CHARACTER) ?: AVATAR_CHARACTER

    fun setAvatarMode(mode: String) {
        prefs.edit().putString(KEY_AVATAR_MODE, mode).apply()
    }

    fun soundEnabled(): Boolean = prefs.getBoolean(KEY_SOUND, true)

    fun setSoundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SOUND, enabled).apply()
    }

    fun autoSaveMemories(): Boolean = prefs.getBoolean(KEY_AUTO_SAVE, true)

    fun setAutoSaveMemories(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SAVE, enabled).apply()
    }

    companion object {
        const val AVATAR_CHARACTER = "character"
        const val AVATAR_ORB = "orb"
        private const val KEY_COMPLETED = "onboarding_completed"
        private const val KEY_AVATAR_MODE = "avatar_mode"
        private const val KEY_SOUND = "sound_enabled"
        private const val KEY_AUTO_SAVE = "auto_save_memories"
    }
}

enum class LisaApiKeyState {
    Empty,
    Invalid,
    Valid,
}

object LisaApiKeyValidator {
    fun validate(raw: String): LisaApiKeyState {
        val key = raw.trim()
        if (key.isEmpty()) return LisaApiKeyState.Empty
        if (key.any { it.isWhitespace() }) return LisaApiKeyState.Invalid
        if (!key.startsWith("AIza")) return LisaApiKeyState.Invalid
        if (key.length !in 25..80) return LisaApiKeyState.Invalid
        if (!key.all { it.isLetterOrDigit() || it == '_' || it == '-' }) return LisaApiKeyState.Invalid
        return LisaApiKeyState.Valid
    }

    fun message(state: LisaApiKeyState): String? = when (state) {
        LisaApiKeyState.Empty -> null
        LisaApiKeyState.Invalid -> "Ye key sahi nahi lag rahi. Dobara check karo."
        LisaApiKeyState.Valid -> "Ye key chal rahi hai. Save dabao."
    }
}

// ---------------------------------------------------------------------------
// Capability ring data
// ---------------------------------------------------------------------------

data class LisaCapability(val label: String, val glyph: String, val angleDeg: Float)

val lisaSplashCapabilities = listOf(
    LisaCapability("Call", "📞", -90f),
    LisaCapability("WhatsApp", "💬", -28f),
    LisaCapability("YouTube", "▶", 18f),
    LisaCapability("Alarm", "⏰", 68f),
    LisaCapability("Phone chalana", "📱", 132f),
    LisaCapability("Gaane", "♫", 178f),
    LisaCapability("Yaad dilana", "🔔", 226f),
)

// ---------------------------------------------------------------------------
// 1. Splash & Neural Awakening
// ---------------------------------------------------------------------------

@Composable
fun LisaSplashOnboardingScreen(
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    onSkip: () -> Unit,
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 0 tap-core, 1 "Main... jaag rahi hoon.", 2 memory line, 3 capability ring,
    // 4 "Bas ek kadam baaki hai...", 5 brand + CTA
    var phase by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(phase) {
        when (phase) {
            1 -> {
                delay(3200)
                phase = 2
            }
            2 -> {
                delay(2600)
                phase = 3
            }
            3 -> {
                delay(3600)
                phase = 4
            }
            4 -> {
                delay(2400)
                phase = 5
            }
        }
    }

    val infinite = rememberInfiniteTransition(label = "lisa_splash")
    val time by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "lisa_splash_time",
    )
    val growthTarget = when (phase) {
        1 -> 0.38f
        2 -> 0.68f
        3, 4 -> 1f
        else -> 0f
    }
    val growth by animateFloatAsState(
        targetValue = growthTarget,
        animationSpec = tween(durationMillis = 1700, easing = FastOutSlowInEasing),
        label = "lisa_constellation_growth",
    )
    val coreSize = when (phase) {
        0 -> 68.dp
        4 -> 92.dp
        5 -> 86.dp
        else -> 74.dp
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val w = maxWidth
        val h = maxHeight
        LisaStarfield(modifier = Modifier.matchParentSize(), starCount = 120, seed = 11)

        Canvas(modifier = Modifier.matchParentSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.42f
            if (growth > 0.01f) {
                drawLisaConstellation(cx, cy, size.minDimension * 0.48f * growth, time, density)
            }
            if (phase == 3) {
                val orbitAlpha = 0.32f
                drawOval(
                    color = Color(0xFF3F74B8).copy(alpha = orbitAlpha),
                    topLeft = Offset(cx - size.minDimension * 0.46f, cy - size.minDimension * 0.19f),
                    size = Size(size.minDimension * 0.92f, size.minDimension * 0.38f),
                    style = Stroke(width = 1.1f * density),
                )
                drawOval(
                    color = Color(0xFF3F74B8).copy(alpha = orbitAlpha * 0.8f),
                    topLeft = Offset(cx - size.minDimension * 0.38f, cy - size.minDimension * 0.26f),
                    size = Size(size.minDimension * 0.76f, size.minDimension * 0.52f),
                    style = Stroke(width = 1.1f * density),
                )
            }
            // Soft blue halo behind the core.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF2F7BFF).copy(alpha = 0.22f),
                        Color.Transparent,
                    ),
                    center = Offset(cx, cy),
                    radius = size.minDimension * 0.32f,
                ),
                radius = size.minDimension * 0.32f,
                center = Offset(cx, cy),
            )
        }

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Chhodo",
                color = LisaPalette.DarkMuted,
                fontSize = 16.sp,
                modifier = Modifier
                    .clickable(onClick = onSkip)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color(0x22FFFFFF))
                    .clickable(onClick = onToggleSound),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = if (soundEnabled) "🔊" else "🔇", fontSize = 17.sp)
            }
        }

        // Lisa AI badge during the opening beat
        if (phase == 0) {
            LisaBadgeLogo(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = h * 0.12f),
            )
        }

        // Glowing neural core
        Box(
            modifier = Modifier
                .offset(x = w * 0.5f - coreSize / 2, y = h * 0.42f - coreSize / 2)
                .size(coreSize)
                .then(
                    if (phase == 0) {
                        Modifier.clickable { phase = 1 }
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            LisaNeuralCore(
                size = coreSize,
                energy = if (phase == 0) 0.55f else 0.9f,
            )
        }

        // Capability ring
        if (phase == 3) {
            val ringRadius = w * 0.33f
            lisaSplashCapabilities.forEachIndexed { index, cap ->
                val appear by animateFloatAsState(
                    targetValue = if (phase == 3) 1f else 0f,
                    animationSpec = tween(durationMillis = 500, delayMillis = index * 110),
                    label = "cap_appear_$index",
                )
                val rad = Math.toRadians(cap.angleDeg.toDouble())
                val cx = w * 0.5f + ringRadius * cos(rad).toFloat()
                val cy = h * 0.42f + ringRadius * sin(rad).toFloat()
                Column(
                    modifier = Modifier
                        .offset(x = cx - 46.dp, y = cy - 27.dp)
                        .width(92.dp)
                        .graphicsLayer { alpha = appear }
                        .clickable {
                            phase = 4
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color(0xCC0A1A30))
                            .border(1.dp, Color(0xFF2E527F), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = cap.glyph, fontSize = 19.sp, color = Color(0xFFCBE2FF))
                    }
                    Text(
                        text = cap.label,
                        color = Color(0xFF93AAC8),
                        fontSize = 10.sp,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                    )
                }
            }
        }

        // Captions / brand block
        if (phase == 5) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = h * 0.585f)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Lisa",
                    color = Color(0xFFE7EEF8),
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 12.sp,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Tumhari AI. Tumhari awaaz.",
                    color = Color(0xFFB9DCFF),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.4.sp,
                )
            }
            LisaPillButton(
                text = "→  Chalo, shuru karte hain",
                onClick = onStart,
                dark = true,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = h * 0.845f)
                    .width(300.dp),
            )
        } else {
            val caption = when (phase) {
                0 -> "Roshni ko chhuo"
                1 -> "Main... jaag rahi hoon."
                2 -> "Tum jo kahoge,\nmain yaad rakhungi."
                4 -> "Bas ek kadam baaki hai..."
                else -> null
            }
            if (caption != null) {
                Text(
                    text = caption,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = h * 0.675f)
                        .padding(horizontal = 28.dp),
                    color = if (phase == 0 || phase == 4) Color(0xFF9FB6D4) else Color(0xFFEAF2FD),
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    lineHeight = 34.sp,
                    letterSpacing = 0.3.sp,
                )
            }
        }

        LisaStepDots(
            count = 4,
            activeIndex = 0,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp),
        )
    }
}

@Composable
private fun LisaBadgeLogo(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .size(96.dp)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF123A75), Color(0xFF07152B)),
                ),
            )
            .border(1.5.dp, Color(0xFF4DA6FF).copy(alpha = 0.8f), shape),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LisaNeuralCore(size = 34.dp, energy = 0.7f)
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "LISA",
                color = Color(0xFFE7F1FF),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
            )
            Text(
                text = "AI",
                color = Color(0xFF8FC2FF),
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
            )
        }
    }
}

private fun DrawScope.drawLisaConstellation(
    cx: Float,
    cy: Float,
    radius: Float,
    time: Float,
    density: Float,
) {
    if (radius <= 2f) return
    val count = 84
    val golden = 2.39996323f
    val pts = List(count) { i ->
        val angle = i * golden + sin((time * 2f * PI).toFloat() + i * 0.7f) * 0.025f
        val r = radius * sqrt((i + 0.7f) / count)
        val jitter = 0.86f + 0.14f * sin(i * 12.9898f)
        Offset(cx + cos(angle) * r * jitter, cy + sin(angle) * r * jitter)
    }
    for (i in pts.indices) {
        for (step in 1..3) {
            val j = (i + step * 13) % count
            if (i == j) continue
            val a = pts[i]
            val b = pts[j]
            val dist = hypot(b.x - a.x, b.y - a.y)
            if (dist < radius * 0.42f) {
                drawLine(
                    color = Color(0xFF3F7DE0).copy(alpha = 0.42f),
                    start = a,
                    end = b,
                    strokeWidth = 1.1f * density,
                )
            }
        }
    }
    pts.forEachIndexed { index, point ->
        val warm = index % 11 == 3 || index % 17 == 5
        drawCircle(
            color = if (warm) Color(0xFFFFC56B) else Color(0xFFC6E4FF),
            radius = if (warm) 2.4f * density else 1.7f * density,
            center = point,
            alpha = 0.9f,
        )
    }
}

// ---------------------------------------------------------------------------
// 2. API Key Setup
// ---------------------------------------------------------------------------

@Composable
fun LisaApiKeyOnboardingScreen(
    initialKey: String,
    hasSavedKey: Boolean,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    onSaveAndContinue: (String) -> Unit,
    onUseExistingKey: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var keyDraft by rememberSaveable { mutableStateOf(initialKey) }
    var pastedNotice by remember { mutableStateOf(false) }
    val state = LisaApiKeyValidator.validate(keyDraft)
    val savedKeyVerified = hasSavedKey && LisaApiKeyValidator.validate(initialKey) == LisaApiKeyState.Valid
    val title = when {
        state == LisaApiKeyState.Valid && savedKeyVerified -> "Chaabi sahi hai! Ab main soch sakti hoon."
        state == LisaApiKeyState.Valid -> "Chaabi sahi hai!"
        hasSavedKey -> "Chaabi sahi hai! Ab main soch sakti hoon."
        else -> "Ab mera dimaag jodte hain."
    }
    LaunchedEffect(pastedNotice) {
        if (pastedNotice) {
            delay(1800)
            pastedNotice = false
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LisaStarfield(modifier = Modifier.matchParentSize(), starCount = 110, seed = 23)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(top = 56.dp, bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = title,
                color = Color(0xFFEAF3FF),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 36.sp,
            )
            Spacer(modifier = Modifier.height(2.dp))

            LisaApiKeyInstruction("1", "Neeche \"Free key lo\" dabao. Google AI Studio khulega.")
            LisaApiKeyInstruction("2", "Apne Google account se sign in karo.")
            LisaApiKeyInstruction("3", "\"Create API key\" dabao. Koi bhi project chuno. Phir \"Copy\" dabao.")
            LisaApiKeyInstruction("4", "Lisa me wapas aao aur \"Paste karo\" dabao.")

            LisaDarkOutlineButton(
                text = "↗  Free key lo",
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse("https://aistudio.google.com/app/apikey"),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
            )

            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Color(0xFFEAF3FF),
                            fontSize = 18.sp,
                            letterSpacing = 1.4.sp,
                        ),
                        cursorBrush = SolidColor(LisaPalette.Blue),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        decorationBox = { inner ->
                            if (keyDraft.isEmpty()) {
                                Text(
                                    text = "Apni key yahan daalo",
                                    color = Color(0xFF6F88A8),
                                    fontSize = 17.sp,
                                )
                            }
                            inner()
                        },
                    )
                    Text(text = "🔒", fontSize = 18.sp)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(Color(0xFF3B6FA8)),
                )
            }

            LisaDarkOutlineButton(
                text = "🔑  Paste karo",
                onClick = {
                    val pasted = clipboard.getText()?.text?.trim().orEmpty()
                    if (pasted.isNotEmpty()) {
                        keyDraft = pasted
                        pastedNotice = true
                    }
                },
            )

            val validationMessage = LisaApiKeyValidator.message(state) ?: if (hasSavedKey && keyDraft.isBlank()) {
                "Saved key mil gayi hai. Aage badh sakte ho."
            } else {
                null
            }
            val validationOk = state == LisaApiKeyState.Valid || (hasSavedKey && keyDraft.isBlank())
            if (validationMessage != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (validationOk) Color(0xFF13293F).copy(alpha = 0.9f) else Color(0xFF3A1B2A).copy(alpha = 0.9f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(20.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (validationOk) LisaPalette.Gold else Color(0xFFFF6B85)),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = validationMessage,
                            color = if (validationOk) Color(0xFFF2E6C9) else Color(0xFFFFC9D3),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            Text(
                text = "Key free hai. Ye encrypted rehti hai aur sirf tumhare liye Lisa chalane me use hoti hai.",
                color = Color(0xFF8FA7C4),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )

            Spacer(modifier = Modifier.height(28.dp))

            LisaPillButton(
                text = "→  Save karke aage badho",
                onClick = { onSaveAndContinue(keyDraft.trim()) },
                enabled = state == LisaApiKeyState.Valid || hasSavedKey,
                dark = true,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Maine key pehle hi daal di hai",
                    color = Color(0xFF8FA7C4),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onUseExistingKey)
                        .padding(vertical = 8.dp),
                )
                Text(
                    text = "Abhi skip karo",
                    color = Color(0xFF8FA7C4),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clickable(onClick = onSkip)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 14.dp, end = 18.dp)
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0x22FFFFFF))
                .clickable(onClick = onToggleSound),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = if (soundEnabled) "🔊" else "🔇", fontSize = 17.sp)
        }

        if (pastedNotice) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 86.dp),
            ) {
                Text(
                    text = "Lisa pasted from your clipboard",
                    color = Color(0xFF1B2559),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                )
            }
        }

        LisaStepDots(
            count = 4,
            activeIndex = 1,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp),
        )
    }
}

@Composable
private fun LisaApiKeyInstruction(number: String, text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .border(1.2.dp, Color(0xFFD9A441), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = number, color = Color(0xFFE7B54C), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = text,
            color = Color(0xFFDCE8F8),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

// ---------------------------------------------------------------------------
// 3. Permissions pipeline — status helpers
// ---------------------------------------------------------------------------

data class LisaRuntimePermissionItem(
    val id: String,
    val title: String,
    val description: String,
    val glyph: String,
    val permissions: List<String>,
)

object LisaPermissionWizard {

    val coreItems: List<LisaRuntimePermissionItem> = listOf(
        LisaRuntimePermissionItem(
            id = "mic",
            title = "Microphone",
            description = "Taaki tum Lisa se baat kar sako. Zaroori hai.",
            glyph = "🎤",
            permissions = listOf(Manifest.permission.RECORD_AUDIO),
        ),
        LisaRuntimePermissionItem(
            id = "notifications",
            title = "Notifications",
            description = "Lisa ki apni notification, jo use background me chalu rakhti hai.",
            glyph = "🔔",
            permissions = listOf(Manifest.permission.POST_NOTIFICATIONS),
        ),
        LisaRuntimePermissionItem(
            id = "camera",
            title = "Camera",
            description = "Taaki wo photo le sake ya jo tum phone se dikhao wo dekh sake.",
            glyph = "📷",
            permissions = listOf(Manifest.permission.CAMERA),
        ),
        LisaRuntimePermissionItem(
            id = "phone",
            title = "Phone calls",
            description = "Taaki wo tumhare liye call laga sake.",
            glyph = "📞",
            permissions = listOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.CALL_PHONE,
            ),
        ),
        LisaRuntimePermissionItem(
            id = "contacts",
            title = "Contacts",
            description = "Taaki sirf naam kaafi ho — number wo khud dhoondh legi.",
            glyph = "👤",
            permissions = listOf(Manifest.permission.READ_CONTACTS),
        ),
        LisaRuntimePermissionItem(
            id = "sms",
            title = "SMS",
            description = "Taaki wo text message bhej sake.",
            glyph = "💬",
            permissions = listOf(Manifest.permission.SEND_SMS),
        ),
        LisaRuntimePermissionItem(
            id = "location",
            title = "Location",
            description = "Mausam, raasta, aur tum kahan ho.",
            glyph = "📍",
            permissions = listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
        ),
        LisaRuntimePermissionItem(
            id = "gallery",
            title = "Gallery aur files",
            description = "Taaki wo koi photo ya file dhoondh sake.",
            glyph = "🖼",
            permissions = listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ),
        ),
        LisaRuntimePermissionItem(
            id = "call_handle",
            title = "Call uthana aur sambhalna",
            description = "Taaki wo call utha sake aur baat khatam kar sake.",
            glyph = "📲",
            permissions = listOf(Manifest.permission.ANSWER_PHONE_CALLS),
        ),
        LisaRuntimePermissionItem(
            id = "bluetooth",
            title = "Bluetooth",
            description = "Taaki wo tumhare earbuds ya car se jud sake.",
            glyph = "🔵",
            permissions = listOf(Manifest.permission.BLUETOOTH_CONNECT),
        ),
    )

    fun effectivePermissions(item: LisaRuntimePermissionItem): List<String> =
        item.permissions.filter { permission ->
            when (permission) {
                Manifest.permission.POST_NOTIFICATIONS -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                Manifest.permission.BLUETOOTH_CONNECT -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                Manifest.permission.READ_MEDIA_IMAGES -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                Manifest.permission.READ_EXTERNAL_STORAGE -> Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2
                else -> true
            }
        }

    fun isGranted(context: Context, item: LisaRuntimePermissionItem): Boolean =
        effectivePermissions(item).all { permission ->
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }

    fun coreGrantedMap(context: Context): Map<String, Boolean> =
        coreItems.associate { it.id to isGranted(context, it) }

    fun missingRuntimePermissions(context: Context): Array<String> =
        coreItems
            .filterNot { isGranted(context, it) }
            .flatMap { effectivePermissions(it) }
            .distinct()
            .toTypedArray()

    // --- System / restricted permissions ---

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return power?.isIgnoringBatteryOptimizations(context.packageName) == true
    }

    fun isOverlayGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(context) else true

    fun isNotificationAccessGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun isAccessibilityGranted(context: Context): Boolean =
        LisaOnboardingPermissions.isAccessibilityEnabled(context)

    fun isDefaultAssistant(context: Context): Boolean {
        val resolver = context.contentResolver
        val assistant = Settings.Secure.getString(resolver, "assistant").orEmpty()
        val voiceInteraction = Settings.Secure.getString(resolver, "voice_interaction_service").orEmpty()
        return assistant.startsWith(context.packageName) || voiceInteraction.startsWith(context.packageName)
    }

    data class LisaSystemStatus(
        val batteryUnrestricted: Boolean,
        val overlayGranted: Boolean,
        val notificationAccessGranted: Boolean,
        val accessibilityEnabled: Boolean,
        val defaultAssistant: Boolean,
    )

    fun systemStatus(context: Context): LisaSystemStatus = LisaSystemStatus(
        batteryUnrestricted = isIgnoringBatteryOptimizations(context),
        overlayGranted = isOverlayGranted(context),
        notificationAccessGranted = isNotificationAccessGranted(context),
        accessibilityEnabled = isAccessibilityGranted(context),
        defaultAssistant = isDefaultAssistant(context),
    )

    fun openBatterySettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val direct = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}"),
            )
            if (!launch(context, direct)) {
                launch(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
    }

    fun openOverlaySettings(context: Context) {
        LisaOnboardingPermissions.openOverlaySettings(context)
    }

    fun openNotificationAccessSettings(context: Context) {
        if (!launch(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) {
            launch(context, Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun openAccessibilitySettings(context: Context) {
        LisaOnboardingPermissions.openAccessibilitySettings(context)
    }

    fun openDefaultAssistantSettings(context: Context) {
        if (!launch(context, Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))) {
            launch(context, Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun openAppDetails(context: Context) {
        LisaOnboardingPermissions.openAppDetails(context)
    }

    private fun launch(context: Context, intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}

// ---------------------------------------------------------------------------
// 3. Permissions step 1 — Core runtime permissions
// ---------------------------------------------------------------------------

@Composable
fun LisaCorePermissionsScreen(
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var statusTick by remember { mutableStateOf(0) }
    val grantedMap = remember(statusTick) { LisaPermissionWizard.coreGrantedMap(context) }
    var helperExpanded by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { statusTick++ }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) statusTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LisaStarfield(modifier = Modifier.matchParentSize(), starCount = 90, seed = 31, accent = Color(0xFF2FA7A0))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 40.dp, bottom = 66.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Text(
                text = "Ab mujhe tumhari awaaz sunni hai, aur tumhara phone sambhalna",
                color = Color(0xFFEAF3FF),
                fontSize = 27.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 35.sp,
            )
            Text(
                text = "Ek tap — Android ek ek karke sab poochega. Sirf microphone zaroori hai; baaki se wo kaam ki banti hai.",
                color = Color(0xFF9DB3CF),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Spacer(modifier = Modifier.height(2.dp))

            LisaPermissionWizard.coreItems.forEach { item ->
                LisaPermissionCard(
                    title = item.title,
                    description = item.description,
                    glyph = item.glyph,
                    granted = grantedMap[item.id] == true,
                    onClick = {
                        val missing = LisaPermissionWizard.effectivePermissions(item).filter { permission ->
                            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
                        }
                        if (missing.isNotEmpty()) {
                            launcher.launch(missing.toTypedArray())
                        }
                    },
                )
                if (item.id == "sms") {
                    LisaRestrictedSettingsHelper(
                        expanded = helperExpanded,
                        onToggle = { helperExpanded = !helperExpanded },
                        onOpenAppInfo = { LisaPermissionWizard.openAppDetails(context) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            LisaPillButton(
                text = "✓  Sab allow karo",
                onClick = {
                    val missing = LisaPermissionWizard.missingRuntimePermissions(context)
                    if (missing.isEmpty()) {
                        statusTick++
                    } else {
                        launcher.launch(missing)
                    }
                },
                dark = true,
            )
            LisaDarkOutlineButton(
                text = "→  Aage badho",
                onClick = onNext,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = "Chhodo",
                    color = Color(0xFF8FA7C4),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clickable(onClick = onSkip)
                        .padding(vertical = 6.dp, horizontal = 6.dp),
                )
            }
        }

        LisaStepDots(
            count = 4,
            activeIndex = 2,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp),
        )
    }
}

@Composable
private fun LisaPermissionCard(
    title: String,
    description: String,
    glyph: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    LisaDarkCard(
        borderColor = if (granted) Color(0xFFB78A2C) else Color(0xFF223F5C),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF122A44)),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = glyph, fontSize = 17.sp)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = Color(0xFFEAF3FF),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = description,
                    color = Color(0xFF9DB3CF),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (granted) {
                Text(text = "✓", color = Color(0xFFF2B84B), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            } else {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, Color(0xFFD9A441), RoundedCornerShape(14.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(text = "Baaki hai", color = Color(0xFFF0C15C), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun LisaRestrictedSettingsHelper(
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenAppInfo: () -> Unit,
) {
    LisaDarkCard(borderColor = Color(0xFF8C6A22)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "💡", fontSize = 16.sp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Switch grey dikh raha hai?",
                    color = Color(0xFFF3E6C4),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (expanded) "Chhupao ⌃" else "Kholo ⌄",
                    color = Color(0xFF9DC7FF),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(onClick = onToggle),
                )
            }
            if (expanded) {
                listOf(
                    "Neeche \"App info kholo\" dabao.",
                    "Upar right me teen dot (⋮) dabao.",
                    "\"Allow restricted settings\" chuno.",
                    "Wapas aa ke switch on karo.",
                ).forEachIndexed { index, line ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .border(1.dp, Color(0xFFD9A441), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("${index + 1}", color = Color(0xFFF0C15C), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(line, color = Color(0xFFE6EEF9), fontSize = 13.sp)
                    }
                }
                LisaDarkOutlineButton(
                    text = "↗  App info kholo",
                    onClick = onOpenAppInfo,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 4. Permissions step 2 — System & restricted settings guide
// ---------------------------------------------------------------------------

@Composable
fun LisaSystemPermissionsScreen(
    onDone: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var statusTick by remember { mutableStateOf(0) }
    val status = remember(statusTick) { LisaPermissionWizard.systemStatus(context) }
    var helpExpanded by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) statusTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val entries = listOf(
        SystemEntry(
            id = "battery",
            title = "Battery – optimisation band",
            description = "Zaroori hai. Iske bina phone background me Lisa ko band kar deta hai aur wo chup ho jaati hai. Tap karo, phir Allow chuno.",
            glyph = "🔋",
            granted = status.batteryUnrestricted,
        ),
        SystemEntry(
            id = "overlay",
            title = "Dusre apps ke upar dikhna",
            description = "Taaki uska orb tum jo bhi kar rahe ho uske upar tair sake.",
            glyph = "🪟",
            granted = status.overlayGranted,
        ),
        SystemEntry(
            id = "notification_access",
            title = "Notification access",
            description = "WhatsApp messages padhne aur kaun call kar raha hai ye jaanne ke liye. List me \"Lisa\" on karo.",
            glyph = "🔔",
            granted = status.notificationAccessGranted,
        ),
        SystemEntry(
            id = "accessibility",
            title = "Accessibility service",
            description = "Taaki wo apps khol sake, tap kar sake aur tumhare liye screen padh sake. List me \"Lisa\" on karo.",
            glyph = "♿",
            granted = status.accessibilityEnabled,
        ),
        SystemEntry(
            id = "default_assistant",
            title = "Default assistant",
            description = "Power button long-press karo ya power button corner se swipe karo aur use bolo, lock screen par bhi. \"LISA\" chuno.",
            glyph = "🎧",
            granted = status.defaultAssistant,
        ),
    )

    Box(modifier = modifier.fillMaxSize()) {
        LisaStarfield(modifier = Modifier.matchParentSize(), starCount = 90, seed = 41, accent = Color(0xFF2F7BFF))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 40.dp, bottom = 66.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            Text(
                text = "Aakhri kadam",
                color = Color(0xFFEAF3FF),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Battery, overlay, notification access, accessibility — ye Android ke system wale hain.\nHar ek par tap karo, system screen khulegi, wahan Allow karo aur wapas aao.",
                color = Color(0xFF9DB3CF),
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
            Spacer(modifier = Modifier.height(2.dp))

            entries.forEach { entry ->
                if (entry.id == "default_assistant") {
                    // Built-in "Switch grey dikh raha hai?" guide card.
                    LisaDarkCard(borderColor = Color(0xFF8C6A22)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Switch grey dikh raha hai?",
                                    color = Color(0xFFF3E6C4),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (helpExpanded) "Kaise theek karein ⌃" else "Kaise theek karein ⌄",
                                    color = Color(0xFF9DC7FF),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { helpExpanded = !helpExpanded },
                                )
                            }
                            Text(
                                text = "App info → ⋮ (upar right) → Allow restricted settings, phir dobara try karo",
                                color = Color(0xFFC9D8EC),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                            )
                            if (helpExpanded) {
                                listOf(
                                    "Neeche \"App info kholo\" dabao.",
                                    "Upar right me teen dot (⋮) dabao.",
                                    "\"Allow restricted settings\" chuno.",
                                    "Wapas aa ke switch on karo.",
                                ).forEachIndexed { index, line ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .border(1.dp, Color(0xFFD9A441), CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("${index + 1}", color = Color(0xFFF0C15C), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(line, color = Color(0xFFE6EEF9), fontSize = 13.sp)
                                    }
                                }
                                LisaDarkOutlineButton(
                                    text = "↗  App info kholo",
                                    onClick = { LisaPermissionWizard.openAppDetails(context) },
                                )
                            }
                        }
                    }
                }
                LisaPermissionCard(
                    title = entry.title,
                    description = entry.description,
                    glyph = entry.glyph,
                    granted = entry.granted,
                    onClick = {
                        when (entry.id) {
                            "battery" -> LisaPermissionWizard.openBatterySettings(context)
                            "overlay" -> LisaPermissionWizard.openOverlaySettings(context)
                            "notification_access" -> LisaPermissionWizard.openNotificationAccessSettings(context)
                            "accessibility" -> LisaPermissionWizard.openAccessibilitySettings(context)
                            "default_assistant" -> LisaPermissionWizard.openDefaultAssistantSettings(context)
                        }
                    },
                )
            }

            Text(
                text = "\"Baaki hai\" wali row par tap karo, uski system screen khulegi — kaam hone par yahan wapas aao. Inme se koi bhi baad me Settings → Advanced → Permissions me badal sakte ho.",
                color = Color(0xFF8FA7C4),
                fontSize = 12.sp,
                lineHeight = 18.sp,
            )

            Spacer(modifier = Modifier.height(2.dp))
            LisaPillButton(
                text = "✓  Ho gaya",
                onClick = onDone,
                dark = true,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = "Baad me",
                    color = Color(0xFF8FA7C4),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clickable(onClick = onSkip)
                        .padding(vertical = 6.dp, horizontal = 10.dp),
                )
            }
        }

        LisaStepDots(
            count = 4,
            activeIndex = 3,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp),
        )
    }
}

private data class SystemEntry(
    val id: String,
    val title: String,
    val description: String,
    val glyph: String,
    val granted: Boolean,
)
