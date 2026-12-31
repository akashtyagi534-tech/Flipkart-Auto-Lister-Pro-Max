package com.lisa.ai.automation

import android.service.notification.NotificationListenerService

/**
 * Minimal listener service so Lisa appears in Android's "Notification access" list
 * (required for the onboarding permission step). Notification content is neither
 * stored nor uploaded by this service.
 */
class LisaNotificationListenerService : NotificationListenerService()
