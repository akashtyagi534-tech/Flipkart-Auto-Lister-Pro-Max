package com.lisa.ai.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.lisa.ai.ui.LisaEdgeGlowOverlay

class LisaWakeForegroundService : Service() {
    private var edgeGlow: LisaEdgeGlowOverlay? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        ensureEdgeGlow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            ACTION_STOP -> {
                edgeGlow?.hideImmediate()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                START_NOT_STICKY
            }
            ACTION_WAKE_GLOW -> {
                ensureEdgeGlow()?.showWakePulse(durationMs = 3200L)
                START_STICKY
            }
            else -> {
                val notification = buildNotification()
                try {
                    startForeground(NOTIFICATION_ID, notification)
                    // Yahan showWakePulse() NAHI — taaki wake guard ON karte hi border permanent na jale
                } catch (err: SecurityException) {
                    Log.w("LisaWakeGuard", "startForeground blocked: ${err.message}")
                    stopSelf()
                    return START_NOT_STICKY
                } catch (err: IllegalStateException) {
                    Log.w("LisaWakeGuard", "startForeground state error: ${err.message}")
                    stopSelf()
                    return START_NOT_STICKY
                } catch (err: Exception) {
                    Log.w("LisaWakeGuard", "Foreground start fallback: ${err.javaClass.simpleName}")
                    stopSelf()
                    return START_NOT_STICKY
                }
                START_STICKY
            }
        }
    }

    override fun onDestroy() {
        edgeGlow?.hideImmediate()
        edgeGlow = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureEdgeGlow(): LisaEdgeGlowOverlay? {
        if (edgeGlow == null &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))
        ) {
            edgeGlow = LisaEdgeGlowOverlay(this)
        }
        return edgeGlow
    }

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
            .setContentTitle("Lisa Active")
            .setContentText("Home ke baad bhi guard active hai.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

    companion object {
        const val CHANNEL_ID = "lisa_wake_guard_channel"
        const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.lisa.ai.action.START_WAKE_GUARD"
        const val ACTION_STOP = "com.lisa.ai.action.STOP_WAKE_GUARD"
        const val ACTION_WAKE_GLOW = "com.lisa.ai.action.WAKE_GLOW"
        private const val PREFS_NAME = "lisa_wake_guard_prefs"
        private const val KEY_ENABLED = "wake_guard_enabled"

        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)

        fun setEnabled(context: Context, enabled: Boolean) {
            safeSetEnabled(context, enabled)
        }

        fun triggerWakeGlow(context: Context) {
            val intent = Intent(context, LisaWakeForegroundService::class.java).apply {
                action = ACTION_WAKE_GLOW
            }
            runCatching { context.startService(intent) }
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
