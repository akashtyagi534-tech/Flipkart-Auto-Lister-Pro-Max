package com.lisa.ai.ui

import android.content.Context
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pure license helpers (JVM-testable, no Android dependencies). */
object LisaLicenseKeys {
    const val DAILY_FREE_SECONDS = 600
    private val KEY_REGEX = Regex("^LISA(-[A-Z0-9]{4}){3}$")

    fun normalize(raw: String): String = raw.trim().uppercase(Locale.US)

    fun isValidKey(raw: String): Boolean = KEY_REGEX.matches(normalize(raw))

    fun formatRemaining(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        val minutes = safe / 60
        val secs = safe % 60
        return String.format(Locale.US, "%d:%02d min", minutes, secs)
    }

    fun bannerLabel(isPro: Boolean, remainingSeconds: Int): String = if (isPro) {
        "Lisa Pro • unlimited baat"
    } else {
        "Free mode • aaj ${formatRemaining(remainingSeconds)} baaki"
    }

    fun remainingAfterConsume(usedSeconds: Int, consumeSeconds: Int): Int =
        (DAILY_FREE_SECONDS - (usedSeconds + consumeSeconds).coerceAtLeast(0)).coerceAtLeast(0)
}

/** Local license / free-minute state backed by private SharedPreferences. */
class LisaLicenseStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        "lisa_license_v1",
        Context.MODE_PRIVATE,
    )

    fun isPro(): Boolean = LisaLicenseKeys.isValidKey(prefs.getString(KEY_LICENSE, null).orEmpty())

    fun activate(rawKey: String): Boolean {
        val normalized = LisaLicenseKeys.normalize(rawKey)
        if (!LisaLicenseKeys.isValidKey(normalized)) return false
        prefs.edit().putString(KEY_LICENSE, normalized).apply()
        return true
    }

    fun remainingSeconds(): Int {
        rolloverIfNeeded()
        if (isPro()) return -1
        return (LisaLicenseKeys.DAILY_FREE_SECONDS - prefs.getInt(KEY_USED, 0)).coerceAtLeast(0)
    }

    fun consumeSeconds(seconds: Int) {
        if (isPro() || seconds <= 0) return
        rolloverIfNeeded()
        val next = (prefs.getInt(KEY_USED, 0) + seconds).coerceAtMost(LisaLicenseKeys.DAILY_FREE_SECONDS)
        prefs.edit().putInt(KEY_USED, next).apply()
    }

    fun bannerLabel(): String = LisaLicenseKeys.bannerLabel(isPro(), remainingSeconds())

    fun isExhausted(): Boolean = !isPro() && remainingSeconds() <= 0

    private fun rolloverIfNeeded() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (prefs.getString(KEY_DAY, null) != today) {
            prefs.edit().putString(KEY_DAY, today).putInt(KEY_USED, 0).apply()
        }
    }

    private companion object {
        const val KEY_LICENSE = "license_key"
        const val KEY_USED = "used_seconds"
        const val KEY_DAY = "used_day"
    }
}

/** Lisa Pro unlock / free-minutes-used modal. Lisa branding only. */
@Composable
fun LisaLicenseModal(
    store: LisaLicenseStore,
    onActivated: () -> Unit,
    onDismiss: () -> Unit,
) {
    var remaining by remember { mutableStateOf(store.remainingSeconds()) }
    var keyDraft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val expired = remaining == 0 && !store.isPro()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x99060D1C))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 22.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFFFFFFFF), Color(0xFFEEF5FF)),
                        ),
                    )
                    .clickable(enabled = false, onClick = {})
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (expired) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFFE1E9)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("⚠", fontSize = 18.sp, color = LisaPalette.Pink)
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Aaj ke free minutes khatam ho gaye",
                            color = LisaPalette.Ink,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = "Aaj ke free minute khatam ho gaye. Kal phir baat karte hain, ya license activate karo to abhi unlimited baat ho sakti hai.",
                        color = LisaPalette.Ink,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                } else {
                    Text(
                        text = "Lisa Pro unlock karo",
                        color = LisaPalette.Ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "Free mode me kuch minute baaki hain. Saare tools aur unlimited baat ke liye license activate karo — ek baar payment, phir hamesha. Neeche apni license key daalo.",
                        color = LisaPalette.InkSoft,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color.White)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Lisa license",
                        color = LisaPalette.InkSoft,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "₹799",
                        color = LisaPalette.Ink,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "One-time payment. Yours for life.",
                        color = LisaPalette.Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    listOf(
                        "Unlimited talk. No daily limit.",
                        "Every tool Lisa has.",
                        "More characters.",
                    ).forEach { line ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("✓", color = Color(0xFF1F9D6B), fontSize = 13.sp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(line, color = LisaPalette.Ink, fontSize = 13.sp)
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFFF2F7FF))
                        .border(1.dp, LisaPalette.Line, RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    BasicTextField(
                        value = keyDraft,
                        onValueChange = {
                            keyDraft = it.uppercase(Locale.US)
                            error = null
                        },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = LisaPalette.Ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp,
                        ),
                        cursorBrush = SolidColor(LisaPalette.Blue),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        decorationBox = { inner ->
                            if (keyDraft.isBlank()) {
                                Text(
                                    text = "LISA-XXXX-XXXX-XXXX",
                                    color = LisaPalette.InkFaint,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.6.sp,
                                )
                            }
                            inner()
                        },
                    )
                }

                error?.let {
                    Text(
                        text = it,
                        color = Color(0xFFD9304F),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                notice?.let {
                    Text(
                        text = it,
                        color = LisaPalette.InkSoft,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(25.dp))
                        .background(Brush.horizontalGradient(listOf(Color(0xFF5AA6FF), Color(0xFF2F7BFF))))
                        .clickable {
                            if (store.activate(keyDraft)) {
                                remaining = store.remainingSeconds()
                                onActivated()
                                onDismiss()
                            } else {
                                error = "Key sahi nahi hai. Format: LISA-XXXX-XXXX-XXXX"
                                notice = null
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Activate karo",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.White)
                        .border(1.dp, LisaPalette.Line, RoundedCornerShape(24.dp))
                        .clickable {
                            error = null
                            notice = "License kharidne ke liye support se baat karo — payment ke baad key milegi. Key format: LISA-XXXX-XXXX-XXXX"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "→ License kharido",
                        color = LisaPalette.Ink,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }

                Text(
                    text = "Ek license = ek phone. Phone badalne par purani key ke liye support se baat karo.",
                    color = LisaPalette.InkSoft,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Support se baat karo",
                        color = LisaPalette.Ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable {
                                notice = "Support: Lisa AI ke andar Settings → About me contact details jald aa rahi hain."
                            }
                            .padding(vertical = 6.dp),
                    )
                    Text(
                        text = "Dobara try karo",
                        color = Color(0xFFD9304F),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clickable {
                                keyDraft = ""
                                error = null
                                notice = null
                            }
                            .padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
}
