package com.mn.island

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Intercepts active notifications and normalizes enabled categories into IslandPayload.
 * Skips ALL parsing immediately when Master Island or a category toggle is false.
 */
class IslandNotifListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        IslandPrefs.init(this)
        IslandStateBus.setNotifListenerConnected(true)
        IslandForegroundService.start(this)

        if (!IslandPrefs.current.masterEnabled) return
        // Seed active high-priority notification on connect (e.g. running timer or media)
        runCatching {
            activeNotifications.orEmpty().forEach { sbn ->
                val payload = PayloadParser.parseNotification(this, sbn) ?: return@forEach
                IslandStateBus.post(payload)
            }
        }
    }

    override fun onListenerDisconnected() {
        IslandStateBus.setNotifListenerConnected(false)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !IslandPrefs.current.masterEnabled) return
        val payload = PayloadParser.parseNotification(this, sbn) ?: return
        IslandStateBus.post(payload)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (IslandStateBus.activePayload?.key == sbn.key) {
            IslandStateBus.dismiss(sbn.key)
            // Promote next highest active notification if one exists
            if (IslandPrefs.current.masterEnabled) {
                runCatching {
                    activeNotifications.orEmpty()
                        .asSequence()
                        .filter { it.key != sbn.key }
                        .mapNotNull { PayloadParser.parseNotification(this, it) }
                        .maxByOrNull { it.category.priority }
                        ?.let { IslandStateBus.post(it, immediate = true) }
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_MODERATE) {
            IconCache.clear()
            GlassDrawableFactory.clearCache()
        }
    }
}
