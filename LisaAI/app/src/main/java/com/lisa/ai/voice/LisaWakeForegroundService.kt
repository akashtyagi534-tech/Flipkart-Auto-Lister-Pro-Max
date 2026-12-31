package com.lisa.ai.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat

class LisaWakeForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        try {
            startForeground(NOTIFICATION_ID, notification)
        } catch (err: SecurityException) {
            Log.w("LisaWakeGuard", "startForeground blocked: ${err.message}")
            stopSelf()
            return START_NOT_STICKY
        } catch (err: IllegalStateException) {
            Log.w("LisaWakeGuard", "startForeground state error: ${err.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Lisa Wake Guard",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lisa Wake Guard (Opt-in)")
            .setContentText("Tap mic anytime if background speech is paused.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

    companion object {
        const val CHANNEL_ID = "lisa_wake_guard_channel"
        const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.lisa.ai.action.START_WAKE_GUARD"
        const val ACTION_STOP = "com.lisa.ai.action.STOP_WAKE_GUARD"
        private const val PREFS_NAME = "lisa_wake_guard_prefs"
        private const val KEY_ENABLED = "wake_guard_enabled"

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)

        fun setEnabled(context: Context, enabled: Boolean) {
            safeSetEnabled(context, enabled)
        }

        fun safeSetEnabled(context: Context, enabled: Boolean): Result<Unit> = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()

            val intent = Intent(context, LisaWakeForegroundService::class.java).apply {
                action = if (enabled) ACTION_START else ACTION_STOP
            }
            if (enabled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } else {
                context.startService(intent)
            }
            Unit
        }.onFailure { err ->
            Log.w("LisaWakeGuard", "Wake guard toggle fallback: ${err.javaClass.simpleName}")
        }
    }
}
