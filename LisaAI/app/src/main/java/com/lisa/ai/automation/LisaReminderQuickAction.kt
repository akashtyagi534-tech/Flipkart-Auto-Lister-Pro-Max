package com.lisa.ai.automation

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.regex.Pattern

data class LisaReminderRequest(
    val message: String,
    val delayMs: Long,
)

object LisaReminderQuickAction {

    const val CHANNEL_ID = "lisa_reminders"
    const val EXTRA_MESSAGE = "extra_reminder_message"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

    private val numberUnitPattern = Pattern.compile(
        """(\d+)\s*(min|mins|minute|minutes|मिनट|sec|secs|second|seconds|सेकंड|hr|hrs|hour|hours|घंटे|घंटा)""",
        Pattern.CASE_INSENSITIVE,
    )

    fun parseDelayMs(input: String): Long? {
        val matcher = numberUnitPattern.matcher(input)
        if (!matcher.find()) return null
        val value = matcher.group(1)?.toLongOrNull() ?: return null
        if (value <= 0L) return null
        val unit = matcher.group(2)?.lowercase().orEmpty()
        return when {
            unit.startsWith("sec") || unit == "सेकंड" -> value * 1_000L
            unit.startsWith("min") || unit == "मिनट" -> value * 60_000L
            unit.startsWith("hr") || unit.startsWith("hour") || unit.startsWith("घंट") -> value * 3_600_000L
            else -> null
        }
    }

    fun parseRequest(input: String, defaultMessage: String = "Lisa reminder"): LisaReminderRequest? {
        val delayMs = parseDelayMs(input) ?: return null
        val cleaned = input
            .replace(numberUnitPattern.toRegex(), "")
            .replace(Regex("""(?i)\b(remind me|reminder|alarm|timer|baad|mein|me|set|karo|laga do|yaad dila|याद दिलाओ|बाद|में|करो|लगा दो)\b"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return LisaReminderRequest(
            message = cleaned.ifBlank { defaultMessage },
            delayMs = delayMs,
        )
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Lisa Reminders",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Offline reminders and quick timers from Lisa AI"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun scheduleReminder(
        context: Context,
        request: LisaReminderRequest,
    ): Boolean = runCatching {
        ensureChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            ?: return@runCatching false

        val requestCode = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()
        val intent = Intent(context, LisaReminderReceiver::class.java).apply {
            putExtra(EXTRA_MESSAGE, request.message)
            putExtra(EXTRA_NOTIFICATION_ID, requestCode)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val triggerAt = System.currentTimeMillis() + request.delayMs
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAt,
            pendingIntent,
        )
        true
    }.getOrDefault(false)
}
