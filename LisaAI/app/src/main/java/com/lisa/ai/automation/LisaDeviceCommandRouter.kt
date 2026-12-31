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

sealed class LisaShortcutResult {
    data class Handled(val spokenReply: String) : LisaShortcutResult()
    data class NeedsConfirmation(
        val actionKey: String,
        val prompt: String,
    ) : LisaShortcutResult()
    object NotAShortcut : LisaShortcutResult()
}

object LisaDeviceCommandRouter {

    fun tryExecute(
        context: Context,
        rawCommand: String,
        hostActivity: Activity? = null,
        onAccessibilityAction: ((String) -> Boolean)? = null,
        onScreenKeepAwakeChange: ((Boolean) -> Unit)? = null,
    ): LisaShortcutResult {
        val trimmed = rawCommand.trim()
        val text = trimmed.lowercase()
        if (text.isBlank()) return LisaShortcutResult.NotAShortcut

        fun accessibility(action: String): Boolean =
            onAccessibilityAction?.invoke(action) == true

        // 1. Torch ("off" hamesha "on" se pehle)
        if (containsAny(text, "torch off", "flashlight off", "टॉर्च बंद करो", "टॉर्च ऑफ", "लाइट बंद करो")) {
            return if (setTorch(context, false)) {
                handled("Torch बंद कर दी.")
            } else {
                handled("Torch बंद नहीं हो पाई.")
            }
        }
        if (containsAny(text, "torch on", "flashlight on", "टॉर्च ऑन", "टॉर्च चालू करो", "लाइट जलाओ")) {
            return if (setTorch(context, true)) {
                handled("Torch चालू कर दी.")
            } else {
                handled("Torch चालू नहीं हो पाई.")
            }
        }

        // 2. Navigation
        if (containsAny(text, "back", "go back", "back jao", "पीछे जाओ", "बैक जाओ")) {
            return if (accessibility("BACK")) handled("Back कर दिया.")
            else handled("Accessibility service चालू करो, फिर Back काम करेगा.")
        }
        if (containsAny(text, "home", "go home", "home jao", "होम जाओ", "होम स्क्रीन")) {
            return if (accessibility("HOME")) handled("Home स्क्रीन खोल दी.")
            else handled("Home action के लिए Accessibility चालू करो.")
        }
        if (containsAny(text, "recent apps", "open recents", "हाल के ऐप", "रिसेंट ऐप खोलो")) {
            return if (accessibility("RECENTS")) handled("Recent apps खोल दिए.")
            else handled("Accessibility service चालू करो.")
        }
        if (containsAny(text, "notification", "notifications", "नोटिफिकेशन दिखाओ", "नोटिफिकेशन खोलो")) {
            return if (accessibility("NOTIFICATIONS")) handled("Notifications खोल दिए.")
            else handled("Accessibility service चालू करो.")
        }
        if (containsAny(text, "quick settings", "quick panel", "क्विक सेटिंग खोलो")) {
            return if (accessibility("QUICK_SETTINGS")) handled("Quick settings खोल दी.")
            else handled("Accessibility service चालू करो.")
        }

        // 3. Scroll
        if (containsAny(text, "scroll down", "नीचे स्क्रॉल", "स्क्रीन नीचे करो")) {
            return if (accessibility("SCROLL_FORWARD")) handled("नीचे स्क्रॉल कर दिया.")
            else handled("Scroll करने के लिए Accessibility चालू करो.")
        }
        if (containsAny(text, "scroll up", "ऊपर स्क्रॉल", "स्क्रीन ऊपर करो")) {
            return if (accessibility("SCROLL_BACKWARD")) handled("ऊपर स्क्रॉल कर दिया.")
            else handled("Scroll करने के लिए Accessibility चालू करो.")
        }

        // 4. Focused field typing (draft only; auto-send nahi)
        val typePrefixes = listOf(
            "type this ", "message type ", "टाइप करो ", "मैसेज लिखो ", "लिखो ", "type ",
        )
        val matchedPrefix = typePrefixes.firstOrNull { text.startsWith(it) }
        if (matchedPrefix != null) {
            val payload = trimmed.drop(matchedPrefix.length).trim()
            if (payload.isNotBlank()) {
                return if (accessibility("TYPE:$payload")) {
                    handled("Text लिख दिया. भेजने से पहले चेक कर लो.")
                } else {
                    handled("Text लिखने के लिए Accessibility चालू करो और पहले text field खोलो.")
                }
            }
        }

        // 5. WhatsApp (chat open / draft only)
        if (text.startsWith("whatsapp chat ") || text.startsWith("व्हाट्सएप चैट ")) {
            val number = extractPhone(trimmed)
            if (number.filter(Char::isDigit).length < 10) {
                return handled("पूरा फोन नंबर बताओ.")
            }
            val clean = number.filter(Char::isDigit)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$clean"))
            return if (openIntent(context, intent)) handled("WhatsApp chat खोल दी.")
            else handled("WhatsApp chat नहीं खुल पाई.")
        }
        if (containsAny(text, "whatsapp business kholo", "open whatsapp business", "व्हाट्सएप बिजनेस खोलो")) {
            return if (launchPackage(context, "com.whatsapp.w4b")) handled("WhatsApp Business खोल दिया.")
            else handled("WhatsApp Business नहीं मिला.")
        }
        if (containsAny(text, "whatsapp kholo", "open whatsapp", "व्हाट्सएप खोलो", "व्हाट्सएप ओपन करो")) {
            return if (launchPackage(context, "com.whatsapp")) handled("WhatsApp खोल दिया.")
            else handled("WhatsApp फोन में नहीं मिला.")
        }

        // 6. Apps
        val apps = listOf(
            Triple("youtube", "com.google.android.youtube", "YouTube"),
            Triple("यूट्यूब", "com.google.android.youtube", "YouTube"),
            Triple("chrome", "com.android.chrome", "Chrome"),
            Triple("क्रोम", "com.android.chrome", "Chrome"),
            Triple("maps", "com.google.android.apps.maps", "Maps"),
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
            text == "open $key" || text == "$key kholo" || text == "$key खोलो" || text == "$key ओपन करो"
        }
        if (matchedApp != null) {
            return if (launchPackage(context, matchedApp.second)) handled("${matchedApp.third} खोल दिया.")
            else handled("${matchedApp.third} फोन में नहीं मिला.")
        }

        // 7. Camera
        if (containsAny(text, "open camera", "camera kholo", "कैमरा खोलो", "कैमरा ऑन")) {
            val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
            return if (openIntent(context, intent)) handled("Camera खोल दिया.")
            else handled("Camera नहीं खुल पाया.")
        }

        // 8. Settings
        val settingAction = when {
            containsAny(text, "wifi settings", "wifi setting", "वाईफाई सेटिंग", "wifi on", "wifi off") ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI
                else Settings.ACTION_WIFI_SETTINGS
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
            return if (openIntent(context, Intent(settingAction))) handled("Settings खोल दी.")
            else handled("Settings नहीं खुल पाई.")
        }

        // 9. Volume (unmute before mute so "unmute" isn't matched by "mute")
        if (containsAny(text, "unmute", "अनम्यूट")) {
            adjustVolume(context, AudioManager.ADJUST_UNMUTE)
            return handled("Volume चालू कर दिया.")
        }
        if (containsAny(text, "volume up", "आवाज बढ़ाओ", "वॉल्यूम बढ़ाओ")) {
            adjustVolume(context, AudioManager.ADJUST_RAISE)
            return handled("Volume बढ़ा दिया.")
        }
        if (containsAny(text, "volume down", "आवाज कम करो", "वॉल्यूम कम करो")) {
            adjustVolume(context, AudioManager.ADJUST_LOWER)
            return handled("Volume कम कर दिया.")
        }
        if (containsAny(text, "mute", "म्यूट करो", "आवाज बंद करो")) {
            adjustVolume(context, AudioManager.ADJUST_MUTE)
            return handled("Volume mute कर दिया.")
        }

        // 10. Screen awake ("off" pehle check karo, warna "screen awake" use match kar lega)
        if (containsAny(text, "screen awake off", "keep screen off", "स्क्रीन जागती मत रखो")) {
            hostActivity?.runOnUiThread {
                hostActivity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onScreenKeepAwakeChange?.invoke(false)
            return handled("Screen awake mode बंद कर दिया.")
        }
        if (containsAny(text, "keep screen on", "screen awake", "स्क्रीन चालू रखो")) {
            hostActivity?.runOnUiThread {
                hostActivity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            onScreenKeepAwakeChange?.invoke(true)
            return handled("Screen awake mode चालू कर दिया.")
        }

        // 11. Alarm
        if (containsAny(text, "alarm kholo", "open alarm", "अलार्म खोलो")) {
            return if (openIntent(context, Intent(AlarmClock.ACTION_SHOW_ALARMS))) handled("Alarm खोल दिया.")
            else handled("Alarm app नहीं खुल पाया.")
        }

        // 12. Dialer (confirmation required)
        if (text.startsWith("call ") || text.startsWith("कॉल करो ")) {
            val number = extractPhone(trimmed)
            if (number.any(Char::isDigit)) {
                return LisaShortcutResult.NeedsConfirmation(
                    actionKey = "DIAL:$number",
                    prompt = "$number पर कॉल करने के लिए dialer खोलूँ?",
                )
            }
        }

        return LisaShortcutResult.NotAShortcut
    }

    fun executeConfirmed(context: Context, actionKey: String): String {
        if (actionKey.startsWith("DIAL:")) {
            val number = extractPhone(actionKey.removePrefix("DIAL:"))
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
            return if (openIntent(context, intent)) "Dialer खोल दिया." else "Dialer नहीं खुल पाया."
        }
        return "Action cancel कर दिया."
    }

    private fun extractPhone(input: String): String =
        input.filterIndexed { index, ch ->
            ch.isDigit() || (ch == '+' && index == input.indexOf('+'))
        }

    private fun containsAny(text: String, vararg phrases: String): Boolean =
        phrases.any { text == it || text.contains(it) }

    private fun handled(message: String): LisaShortcutResult =
        LisaShortcutResult.Handled(message)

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
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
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
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        } catch (_: Exception) {
        }
    }
}
