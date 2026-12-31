package com.lisa.ai.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Pure update-prompt model: version comparison, prompt-once rules and copy.
 * Kept framework-free so it is unit-testable on the JVM.
 */
data class LisaUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val downloadUrl: String = LisaUpdateModel.RELEASE_APK_URL,
) {
    val isAvailable: Boolean
        get() = LisaUpdateModel.compareVersions(latestVersion, currentVersion) > 0

    val title: String
        get() = LisaUpdateModel.title(latestVersion)

    val body: String
        get() = LisaUpdateModel.body()
}

object LisaUpdateModel {

    const val RELEASE_APK_URL =
        "https://github.com/akashtyagi534-tech/Flipkart-Auto-Lister-Pro-Max/releases/download/lisaai-latest/app-release.apk"

    const val RELEASE_API_URL =
        "https://api.github.com/repos/akashtyagi534-tech/Flipkart-Auto-Lister-Pro-Max/releases/tags/lisaai-latest"

    /** Demo/update-channel version seeded once so the prompt is visible in-app. */
    const val SEEDED_NEXT_VERSION = "1.1.0"

    fun parseVersion(raw: String): List<Int> =
        raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split('.')
            .map { part -> part.toIntOrNull() ?: 0 }

    /** Returns > 0 when [a] is newer than [b], 0 when equal, < 0 when older. */
    fun compareVersions(a: String, b: String): Int {
        val left = parseVersion(a)
        val right = parseVersion(b)
        val size = maxOf(left.size, right.size)
        for (index in 0 until size) {
            val l = left.getOrElse(index) { 0 }
            val r = right.getOrElse(index) { 0 }
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    fun title(latestVersion: String): String = "Lisa v$latestVersion ready hai"

    fun body(): String =
        "Download ho chuka hai aur check bhi. Install dabao — phone ek baar poochega, bas Install bolna. " +
            "Data, memories aur license waise ke waise rahenge."

    fun shouldShow(
        currentVersion: String,
        latestVersion: String?,
        dismissedVersion: String?,
    ): Boolean {
        if (latestVersion.isNullOrBlank()) return false
        if (!LisaUpdateInfo(currentVersion, latestVersion).isAvailable) return false
        return dismissedVersion != latestVersion
    }

    fun pickPendingVersion(
        currentVersion: String,
        storedPending: String?,
        seededOnce: Boolean,
    ): String? {
        if (!storedPending.isNullOrBlank()) return storedPending
        if (seededOnce) return null
        return if (compareVersions(SEEDED_NEXT_VERSION, currentVersion) > 0) {
            SEEDED_NEXT_VERSION
        } else {
            null
        }
    }
}

/** Private prefs for the pending-update / dismissed flags. */
class LisaUpdateStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "lisa_update_v1",
        Context.MODE_PRIVATE,
    )

    fun pendingVersion(): String? = prefs.getString(KEY_PENDING, null)

    fun seededOnce(): Boolean = prefs.getBoolean(KEY_SEEDED, false)

    fun dismissedVersion(): String? = prefs.getString(KEY_DISMISSED, null)

    fun resolvePendingVersion(currentVersion: String): String? {
        val picked = LisaUpdateModel.pickPendingVersion(
            currentVersion = currentVersion,
            storedPending = pendingVersion(),
            seededOnce = seededOnce(),
        )
        if (!seededOnce()) {
            prefs.edit().putBoolean(KEY_SEEDED, true).apply()
            if (picked != null) {
                prefs.edit().putString(KEY_PENDING, picked).apply()
            }
        }
        return picked
    }

    fun shouldShow(currentVersion: String): Boolean = LisaUpdateModel.shouldShow(
        currentVersion = currentVersion,
        latestVersion = resolvePendingVersion(currentVersion),
        dismissedVersion = dismissedVersion(),
    )

    fun dismiss(version: String) {
        prefs.edit().putString(KEY_DISMISSED, version).apply()
    }

    fun clearPending() {
        prefs.edit().remove(KEY_PENDING).apply()
    }

    private companion object {
        const val KEY_PENDING = "pending_version"
        const val KEY_SEEDED = "seeded_once"
        const val KEY_DISMISSED = "dismissed_version"
    }
}

object LisaUpdateInstaller {
    /**
     * Opens the signed release APK download with the system browser / download manager.
     * The user confirms installation in Android's own package installer.
     */
    fun launchInstall(context: Context, downloadUrl: String = LisaUpdateModel.RELEASE_APK_URL): Boolean =
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
}

@Composable
fun LisaUpdatePromptDialog(
    info: LisaUpdateInfo,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x88060D1C))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(Color.White)
                    .clickable(enabled = false, onClick = {})
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .height(48.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF5AA6FF), Color(0xFF2F7BFF)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "⬇", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = info.title,
                    color = LisaPalette.Ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = info.body,
                    color = LisaPalette.InkSoft,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Baad me",
                        color = LisaPalette.InkSoft,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF5AA6FF), Color(0xFF2F7BFF)),
                                ),
                            )
                            .clickable(onClick = onInstall)
                            .padding(horizontal = 24.dp, vertical = 11.dp),
                    ) {
                        Text(
                            text = "Install",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}
