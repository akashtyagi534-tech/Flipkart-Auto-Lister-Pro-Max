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
    private var alwaysOnActive = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        ensureEdgeGlow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            ACTION_STOP,
            LisaAlwaysOnWakeController.ACTION_STOP_ALWAYS_ON -> {
                alwaysOnActive = false
                stopWakeService()
                START_NOT_STICKY
            }

            LisaAlwaysOnWakeController.ACTION_START_ALWAYS_ON -> {
                if (!ensureForegroundNotification()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                attachRegisteredDetector()
                if (!alwaysOnActive) {
                    alwaysOnActive = true
                    val wakePackReport = LisaWakePackValidator.inspect(applicationContext)
                    if (wakePackReport.ready) {
                        onOfflineWakeWordDetected()
                    } else {
                        showWakePulse(1800L)
                    }
                }
                START_STICKY
            }

            ACTION_WAKE_GLOW -> {
                showWakePulse(3200L)
                START_STICKY
            }

            else -> {
                if (!ensureForegroundNotification()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                attachRegisteredDetector()
                START_STICKY
            }
        }
    }

    fun onOfflineWakeWordDetected() {
        showWakePulse(3200L)
        onWakeCallback?.invoke()
    }

    override fun onDestroy() {
        alwaysOnActive = false
        LisaWakeWordEngine.release()
        edgeGlow?.hideImmediate()
        edgeGlow = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureForegroundNotification(): Boolean {
        return try {
            startForeground(NOTIFICATION_ID, buildNotification())
            true
        } catch (err: Exception) {
            Log.w("LisaWakeGuard", "Foreground start fallback: ${err.javaClass.simpleName}")
            false
        }
    }

    private fun attachRegisteredDetector() {
        registeredDetector?.let { detector ->
            LisaWakeWordEngine.attachDetector(
                context = applicationContext,
                detector = detector,
            ) {
                onOfflineWakeWordDetected()
            }
        }
    }

    private fun stopWakeService() {
        LisaWakeWordEngine.stop()
        edgeGlow?.hideImmediate()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun showWakePulse(durationMs: Long) {
        ensureEdgeGlow()?.showWakePulse(durationMs)
    }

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
                NotificationManager.IMPORTANCE_LOW,
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val wakePackReport = LisaWakePackValidator.inspect(applicationContext)
        val packStatus = if (wakePackReport.ready) "Hey Lisa Ready" else "Wake Pack Pending"
        val contentText = if (LisaAlwaysOnWakeController.isEnabled(applicationContext)) {
            "Wake Pad ON — $packStatus"
        } else {
            "Home ke baad bhi guard active — $packStatus"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Lisa Active")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "lisa_wake_guard_channel"
        const val NOTIFICATION_ID = 4109
        const val ACTION_START = "com.lisa.ai.action.START_WAKE_GUARD"
        const val ACTION_STOP = "com.lisa.ai.action.STOP_WAKE_GUARD"
        const val ACTION_WAKE_GLOW = "com.lisa.ai.action.WAKE_GLOW"
        private const val PREFS_NAME = "lisa_wake_guard_prefs"
        private const val KEY_ENABLED = "wake_guard_enabled"

        @Volatile
        private var onWakeCallback: (() -> Unit)? = null

        @Volatile
        private var registeredDetector: LisaWakeWordDetector? = null

        fun setOnWakeCallback(callback: (() -> Unit)?) {
            onWakeCallback = callback
        }

        fun registerWakeDetector(detector: LisaWakeWordDetector?) {
            registeredDetector = detector
        }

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

        fun triggerWakeNow() {
            onWakeCallback?.invoke()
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
