package com.lisa.ai.automation

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.WindowManager

sealed class LisaCommandResult {
    data class Handled(
        val spokenReply: String,
        val success: Boolean = true,
    ) : LisaCommandResult()

    data class NeedsConfirmation(
        val actionKey: String,
        val prompt: String,
    ) : LisaCommandResult()

    object NotHandled : LisaCommandResult()
}

/**
 * Single offline/device command router (no duplicate router).
 * All local shortcuts run here first; anything not matched goes to Gemini.
 */
object OfflineCommandRouter {

    fun route(
        context: Context,
        rawInput: String,
        hostActivity: Activity? = null,
        onCallAction: ((answer: Boolean) -> Boolean)? = null,
        onAccessibilityAction: ((String) -> Boolean)? = null,
        onScreenKeepAwakeChange: ((Boolean) -> Unit)? = null,
    ): LisaCommandResult {
        val trimmed = rawInput.trim()
        val text = trimmed.lowercase()
        if (text.isBlank()) return LisaCommandResult.NotHandled

        fun acc(action: String): Boolean =
            onAccessibilityAction?.invoke(action) == true

        // 0. Existing call controls (preserved from the original offline router)
        if (containsAny(
                text,
                "call uthao",
                "call utha",
                "phone utha",
                "answer call",
                "receive call",
                "call pick",
                "कॉल उठाओ",
            )
        ) {
            val ok = onCallAction?.invoke(true) == true
            return LisaCommandResult.Handled(
                if (ok) "Call receive कर ली." else "Call receive नहीं हो पाई.",
                ok,
            )
        }
        if (containsAny(
                text,
                "call kato",
                "call kaat",
                "phone kaat",
                "end call",
                "hang up",
                "disconnect call",
                "कॉल काटो",
            )
        ) {
            val ok = onCallAction?.invoke(false) == true
            return LisaCommandResult.Handled(
                if (ok) "Call disconnect कर दी." else "Call disconnect नहीं हो पाई.",
                ok,
            )
        }

        // 1. Torch ("off" always before "on")
        if (containsAny(
                text,
                "torch off",
                "flashlight off",
                "टॉर्च बंद करो",
                "टॉर्च ऑफ",
                "लाइट बंद करो",
            )
        ) {
            val ok = setTorch(context, false)
            return LisaCommandResult.Handled(
                if (ok) "Torch बंद कर दी." else "Torch बंद नहीं हो पाई.",
                ok,
            )
        }
        if (containsAny(
                text,
                "torch on",
                "flashlight on",
                "टॉर्च ऑन",
                "टॉर्च चालू करो",
                "लाइट जलाओ",
            )
        ) {
            val ok = setTorch(context, true)
            return LisaCommandResult.Handled(
                if (ok) "Torch चालू कर दी." else "Torch चालू नहीं हो पाई.",
                ok,
            )
        }

        // 2. Navigation & scroll (accessibility)
        if (containsAny(text, "back", "go back", "back jao", "पीछे जाओ", "बैक जाओ")) {
            val ok = acc("BACK")
            return LisaCommandResult.Handled(
                if (ok) "Back कर दिया." else "Accessibility service चालू करो.",
                ok,
            )
        }
        if (containsAny(text, "home", "go home", "home jao", "होम जाओ", "होम स्क्रीन")) {
            val ok = acc("HOME")
            return LisaCommandResult.Handled(
                if (ok) "Home स्क्रीन खोल दी." else "Accessibility service चालू करो.",
                ok,
            )
        }
        if (containsAny(text, "recent apps", "open recents", "हाल के ऐप", "रिसेंट ऐप")) {
            val ok = acc("RECENTS")
            return LisaCommandResult.Handled(
                if (ok) "Recent apps खोल दिए." else "Accessibility service चालू करो.",
                ok,
            )
        }
        if (containsAny(text, "notifications", "notification", "नोटिफिकेशन दिखाओ", "नोटिफिकेशन खोलो")) {
            val ok = acc("NOTIFICATIONS")
            return LisaCommandResult.Handled(
                if (ok) "Notifications खोल दिए." else "Accessibility service चालू करो.",
                ok,
            )
        }
        if (containsAny(text, "quick settings", "quick panel", "क्विक सेटिंग")) {
            val ok = acc("QUICK_SETTINGS")
            return LisaCommandResult.Handled(
                if (ok) "Quick settings खोल दी." else "Accessibility service चालू करो.",
                ok,
            )
        }
        if (containsAny(text, "scroll down", "नीचे स्क्रॉल", "स्क्रीन नीचे")) {
            val ok = acc("SCROLL_FORWARD")
            return LisaCommandResult.Handled(
                if (ok) "नीचे स्क्रॉल कर दिया." else "Scroll के लिए Accessibility चालू करो.",
                ok,
            )
        }
        if (containsAny(text, "scroll up", "ऊपर स्क्रॉल", "स्क्रीन ऊपर")) {
            val ok = acc("SCROLL_BACKWARD")
            return LisaCommandResult.Handled(
                if (ok) "ऊपर स्क्रॉल कर दिया." else "Scroll के लिए Accessibility चालू करो.",
                ok,
            )
        }

        // 3. Append vs Replace typing (draft only; auto-send nahi)
        val appendPrefixes = listOf(
            "append ",
            "add text ",
            "आगे जोड़ो ",
            "जोड़कर लिखो ",
        )
        val appendPrefix = appendPrefixes.firstOrNull { text.startsWith(it) }
        if (appendPrefix != null) {
            val payload = trimmed.drop(appendPrefix.length).trim()
            if (payload.isNotBlank()) {
                val ok = acc("APPEND:$payload")
                return LisaCommandResult.Handled(
                    if (ok) "मौजूदा text के आगे जोड़ दिया."
                    else "Append के लिए Accessibility चालू करो.",
                    ok,
                )
            }
        }

        val replacePrefixes = listOf(
            "replace with ",
            "type this ",
            "message type ",
            "टाइप करो ",
            "मैसेज लिखो ",
            "लिखो ",
            "type ",
        )
        val replacePrefix = replacePrefixes.firstOrNull { text.startsWith(it) }
        if (replacePrefix != null) {
            val payload = trimmed.drop(replacePrefix.length).trim()
            if (payload.isNotBlank()) {
                val ok = acc("REPLACE:$payload")
                return LisaCommandResult.Handled(
                    if (ok) "Text लिख दिया (replace). भेजने से पहले चेक कर लो."
                    else "Typing के लिए Accessibility चालू करो.",
                    ok,
                )
            }
        }

        // 4. WhatsApp (open/draft only — auto-send never happens)
        if (text.startsWith("whatsapp chat ") || text.startsWith("व्हाट्सएप चैट ")) {
            val digits = extractPhone(trimmed).filter(Char::isDigit)
            if (digits.length < 10) {
                return LisaCommandResult.Handled("पूरा फोन नंबर बताओ.", false)
            }
            val ok = openIntent(
                context,
                Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")),
            )
            return LisaCommandResult.Handled(
                if (ok) "WhatsApp chat खोल दी." else "WhatsApp chat नहीं खुल पाई.",
                ok,
            )
        }
        if (containsAny(text, "whatsapp business", "व्हाट्सएप बिजनेस")) {
            val ok = launchPackage(context, "com.whatsapp.w4b")
            return LisaCommandResult.Handled(
                if (ok) "WhatsApp Business खोल दिया." else "WhatsApp Business नहीं मिला.",
                ok,
            )
        }
        if (containsAny(text, "whatsapp", "व्हाट्सएप")) {
            val ok = launchPackage(context, "com.whatsapp")
            return LisaCommandResult.Handled(
                if (ok) "WhatsApp खोल दिया." else "WhatsApp नहीं मिला.",
                ok,
            )
        }

        // 5. Common apps
        val apps = listOf(
            Triple("youtube", "com.google.android.youtube", "YouTube"),
            Triple("यूट्यूब", "com.google.android.youtube", "YouTube"),
            Triple("chrome", "com.android.chrome", "Chrome"),
            Triple("क्रोम", "com.android.chrome", "Chrome"),
            Triple("maps", "com.google.android.apps.maps", "Maps"),
            Triple("मैप", "com.google.android.apps.maps", "Maps"),
            Triple("गूगल मैप", "com.google.android.apps.maps", "Maps"),
            Triple("gmail", "com.google.android.gm", "Gmail"),
            Triple("जीमेल", "com.google.android.gm", "Gmail"),
            Triple("instagram", "com.instagram.android", "Instagram"),
            Triple("इंस्टाग्राम", "com.instagram.android", "Instagram"),
            Triple("facebook", "com.facebook.katana", "Facebook"),
            Triple("फेसबुक", "com.facebook.katana", "Facebook"),
            Triple("telegram", "org.telegram.messenger", "Telegram"),
            Triple("टेलीग्राम", "org.telegram.messenger", "Telegram"),
            Triple("settings", "com.android.settings", "Settings"),
            Triple("सेटिंग", "com.android.settings", "Settings"),
        )
        val matchedApp = apps.firstOrNull { (key, _, _) ->
            text == "open $key" ||
                text == "$key kholo" ||
                text == "$key खोलो" ||
                text == "$key ओपन करो"
        }
        if (matchedApp != null) {
            val ok = launchPackage(context, matchedApp.second)
            return LisaCommandResult.Handled(
                if (ok) "${matchedApp.third} खोल दिया." else "${matchedApp.third} नहीं मिला.",
                ok,
            )
        }

        // 6. Camera / alarm
        if (containsAny(text, "open camera", "camera kholo", "कैमरा खोलो", "कैमरा ऑन") ||
            text == "camera" || text == "कैमरा"
        ) {
            val ok = openIntent(context, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            return LisaCommandResult.Handled(
                if (ok) "Camera खोल दिया." else "Camera नहीं खुल पाया.",
                ok,
            )
        }
        if (containsAny(text, "alarm kholo", "open alarm", "अलार्म खोलो") ||
            text == "alarm" || text == "अलार्म"
        ) {
            val ok = openIntent(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))
            return LisaCommandResult.Handled(
                if (ok) "Alarm खोल दिया." else "Alarm नहीं खुल पाया.",
                ok,
            )
        }

        // 7. Settings panels
        val settingAction = when {
            containsAny(
                text,
                "wifi settings",
                "wifi setting",
                "वाईफाई सेटिंग",
                "wifi on",
                "wifi off",
            ) -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Settings.Panel.ACTION_WIFI
            } else {
                Settings.ACTION_WIFI_SETTINGS
            }

            containsAny(text, "bluetooth settings", "bluetooth setting", "ब्लूटूथ सेटिंग") ->
                Settings.ACTION_BLUETOOTH_SETTINGS

            containsAny(text, "display settings", "डिस्प्ले सेटिंग") ->
                Settings.ACTION_DISPLAY_SETTINGS

            containsAny(text, "sound settings", "आवाज सेटिंग") ->
                Settings.ACTION_SOUND_SETTINGS

            containsAny(text, "location settings", "लोकेशन सेटिंग") ->
                Settings.ACTION_LOCATION_SOURCE_SETTINGS

            containsAny(text, "accessibility settings", "एक्सेसिबिलिटी सेटिंग") ->
                Settings.ACTION_ACCESSIBILITY_SETTINGS

            else -> null
        }
        if (settingAction != null) {
            val ok = openIntent(context, Intent(settingAction))
            return LisaCommandResult.Handled(
                if (ok) "Settings खोल दी." else "Settings नहीं खुल पाई.",
                ok,
            )
        }

        // 8. Volume ("unmute" before "mute")
        if (containsAny(text, "unmute", "अनम्यूट")) {
            adjustVolume(context, AudioManager.ADJUST_UNMUTE)
            return LisaCommandResult.Handled("Volume चालू कर दिया.")
        }
        if (containsAny(text, "volume up", "आवाज बढ़ाओ", "वॉल्यूम बढ़ाओ")) {
            adjustVolume(context, AudioManager.ADJUST_RAISE)
            return LisaCommandResult.Handled("Volume बढ़ा दिया.")
        }
        if (containsAny(text, "volume down", "आवाज कम करो", "वॉल्यूम कम करो")) {
            adjustVolume(context, AudioManager.ADJUST_LOWER)
            return LisaCommandResult.Handled("Volume कम कर दिया.")
        }
        if (containsAny(text, "mute", "म्यूट करो", "आवाज बंद करो")) {
            adjustVolume(context, AudioManager.ADJUST_MUTE)
            return LisaCommandResult.Handled("Volume mute कर दिया.")
        }

        // 9. Screen awake ("off" before "on")
        if (containsAny(
                text,
                "screen awake off",
                "keep screen off",
                "स्क्रीन जागती मत रखो",
            )
        ) {
            hostActivity?.runOnUiThread {
                hostActivity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onScreenKeepAwakeChange?.invoke(false)
            return LisaCommandResult.Handled("Screen awake mode बंद कर दिया.")
        }
        if (containsAny(text, "keep screen on", "screen awake", "स्क्रीन चालू रखो")) {
            hostActivity?.runOnUiThread {
                hostActivity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onScreenKeepAwakeChange?.invoke(true)
            return LisaCommandResult.Handled("Screen awake mode चालू कर दिया.")
        }

        // 10. Confirmation-gated dialer
        if (text.startsWith("call ") || text.startsWith("कॉल करो ")) {
            val number = extractPhone(trimmed)
            if (number.any(Char::isDigit)) {
                return LisaCommandResult.NeedsConfirmation(
                    actionKey = "DIAL:$number",
                    prompt = "$number पर कॉल करने के लिए dialer खोलूँ?",
                )
            }
        }

        return LisaCommandResult.NotHandled
    }

    fun executeConfirmed(context: Context, actionKey: String): LisaCommandResult.Handled {
        if (actionKey.startsWith("DIAL:")) {
            val number = extractPhone(actionKey.removePrefix("DIAL:"))
            val ok = openIntent(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
            return LisaCommandResult.Handled(
                if (ok) "Dialer खोल दिया." else "Dialer नहीं खुल पाया.",
                ok,
            )
        }
        return LisaCommandResult.Handled("Action cancel कर दिया.", false)
    }

    private fun extractPhone(input: String): String =
        input.filterIndexed { index, ch ->
            ch.isDigit() || (ch == '+' && index == input.indexOf('+'))
        }

    private fun containsAny(text: String, vararg phrases: String): Boolean =
        phrases.any { text == it || text.contains(it) }

    private fun launchPackage(context: Context, packageName: String): Boolean {
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun openIntent(context: Context, intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun setTorch(context: Context, enabled: Boolean): Boolean {
        return try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = manager.cameraIdList.firstOrNull { cameraId ->
                val chars = manager.getCameraCharacteristics(cameraId)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    chars.get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            } ?: return false
            manager.setTorchMode(id, enabled)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun adjustVolume(context: Context, direction: Int) {
        try {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                direction,
                AudioManager.FLAG_SHOW_UI,
            )
        } catch (_: Exception) {
        }
    }
}
