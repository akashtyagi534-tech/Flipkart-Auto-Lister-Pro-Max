package com.lisa.ai.automation

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.lisa.ai.companion.LisaSocialNotificationBus

/**
 * Notification access listener already declared in AndroidManifest.xml
 * (`BIND_NOTIFICATION_LISTENER_SERVICE`).
 *
 * It forwards allowlisted social/chat notifications (WhatsApp, Instagram, Telegram,
 * Facebook/Messenger, Phone/SMS) to [LisaSocialNotificationBus], which keeps only the
 * latest in-memory reply drafts. Nothing is persisted or uploaded, and any drafted reply
 * is sent only after the user explicitly confirms inside Lisa.
 */
class LisaNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val current = sbn ?: return
        if (current.packageName == packageName) return
        runCatching { LisaSocialNotificationBus.captureNotification(current) }
    }
}
