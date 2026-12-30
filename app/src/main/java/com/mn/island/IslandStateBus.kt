package com.mn.island

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Lightweight main-thread state bus connecting NotificationListenerService,
 * AccessibilityService overlay, ForegroundService, and MainActivity preview.
 * Includes payload deduplication, update throttling, and Copy & Go auto-dismiss.
 */
object IslandStateBus {
    private const val UPDATE_THROTTLE_MS = 180L
    const val COPY_GO_TIMEOUT_MS = 5_000L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val payloadListeners = CopyOnWriteArraySet<(IslandPayload?) -> Unit>()
    private val statusListeners = CopyOnWriteArraySet<() -> Unit>()

    @Volatile
    var activePayload: IslandPayload? = null
        private set

    @Volatile
    var lastDedupKey: String = ""
        private set

    @Volatile
    var foregroundServiceRunning: Boolean = false
        private set

    @Volatile
    var accessibilityConnected: Boolean = false
        private set

    @Volatile
    var notifListenerConnected: Boolean = false
        private set

    private var lastEmitElapsedMs: Long = 0L
    private var pendingPayload: IslandPayload? = null
    private var hasPending: Boolean = false

    private val autoDismissRunnable = Runnable {
        val current = activePayload
        if (current != null && current.category == IslandCategory.COPY_GO && IslandPrefs.current.copyGoAutoDismiss) {
            dismiss(current.key)
        }
    }

    private val throttledEmitRunnable = Runnable {
        if (hasPending) {
            val payload = pendingPayload
            pendingPayload = null
            hasPending = false
            commitPayload(payload)
        }
    }

    fun post(payload: IslandPayload, immediate: Boolean = false) {
        if (!IslandPrefs.current.isCategoryEnabled(payload.category)) return

        val fingerprint = payload.dedupKey()
        if (fingerprint == lastDedupKey && activePayload?.key == payload.key) {
            return
        }

        val current = activePayload
        if (!immediate && current != null && current.key != payload.key &&
            !current.isPreview && current.category.priority > payload.category.priority
        ) {
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (immediate || now - lastEmitElapsedMs >= UPDATE_THROTTLE_MS || current?.key != payload.key) {
            mainHandler.removeCallbacks(throttledEmitRunnable)
            hasPending = false
            pendingPayload = null
            mainHandler.post { commitPayload(payload) }
        } else {
            pendingPayload = payload
            hasPending = true
            mainHandler.removeCallbacks(throttledEmitRunnable)
            mainHandler.postDelayed(throttledEmitRunnable, UPDATE_THROTTLE_MS - (now - lastEmitElapsedMs))
        }
    }

    private fun commitPayload(payload: IslandPayload?) {
        mainHandler.removeCallbacks(autoDismissRunnable)
        lastEmitElapsedMs = SystemClock.elapsedRealtime()
        activePayload = payload
        lastDedupKey = payload?.dedupKey() ?: ""
        if (payload != null && payload.category == IslandCategory.COPY_GO &&
            IslandPrefs.current.copyGoAutoDismiss
        ) {
            mainHandler.postDelayed(autoDismissRunnable, COPY_GO_TIMEOUT_MS)
        }
        payloadListeners.forEach { it(payload) }
    }

    fun cancelCopyGoAutoDismiss() {
        mainHandler.removeCallbacks(autoDismissRunnable)
    }

    fun dismiss(key: String? = null) {
        mainHandler.post {
            val current = activePayload ?: return@post
            if (key == null || current.key == key) {
                commitPayload(null)
            }
        }
    }

    fun onPrefsChanged(snapshot: IslandPrefsSnapshot) {
        val current = activePayload ?: return
        if (!snapshot.isCategoryEnabled(current.category)) {
            dismiss(current.key)
        } else if (current.category == IslandCategory.COPY_GO &&
            current.copyGoType != null &&
            !snapshot.isCopyGoTypeEnabled(current.copyGoType)
        ) {
            dismiss(current.key)
        } else if (!snapshot.copyGoAutoDismiss && current.category == IslandCategory.COPY_GO) {
            cancelCopyGoAutoDismiss()
        }
    }

    fun setForegroundRunning(running: Boolean) {
        if (foregroundServiceRunning != running) {
            foregroundServiceRunning = running
            notifyStatus()
        }
    }

    fun setAccessibilityConnected(connected: Boolean) {
        if (accessibilityConnected != connected) {
            accessibilityConnected = connected
            notifyStatus()
        }
    }

    fun setNotifListenerConnected(connected: Boolean) {
        if (notifListenerConnected != connected) {
            notifListenerConnected = connected
            notifyStatus()
        }
    }

    fun addPayloadListener(listener: (IslandPayload?) -> Unit) {
        payloadListeners.add(listener)
    }

    fun removePayloadListener(listener: (IslandPayload?) -> Unit) {
        payloadListeners.remove(listener)
    }

    fun addStatusListener(listener: () -> Unit) {
        statusListeners.add(listener)
    }

    fun removeStatusListener(listener: () -> Unit) {
        statusListeners.remove(listener)
    }

    private fun notifyStatus() {
        mainHandler.post { statusListeners.forEach { it() } }
    }
}
