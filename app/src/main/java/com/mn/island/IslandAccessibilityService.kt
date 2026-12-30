package com.mn.island

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Renders a single reusable TYPE_ACCESSIBILITY_OVERLAY window anchored directly beneath
 * safeInsetTop so waterdrop notch and status bar icon touch zones are never blocked.
 */
class IslandAccessibilityService : AccessibilityService() {
    private var windowManager: WindowManager? = null
    private var overlayRoot: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var viewController: IslandViewController? = null
    private var isWindowAttached: Boolean = false

    private val payloadListener: (IslandPayload?) -> Unit = { payload ->
        renderPayload(payload)
    }

    private val prefsListener: (IslandPrefsSnapshot) -> Unit = { snapshot ->
        if (!snapshot.masterEnabled) {
            renderPayload(null)
        } else {
            renderPayload(IslandStateBus.activePayload)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        IslandPrefs.init(this)
        windowManager = getSystemService(WindowManager::class.java)
        initSingleOverlayView()
        IslandStateBus.setAccessibilityConnected(true)
        IslandStateBus.addPayloadListener(payloadListener)
        IslandPrefs.addListener(prefsListener)

        // Anchor persistent foreground service priority as part of non-root lmkd immunity stack
        IslandForegroundService.start(this)
        renderPayload(IslandStateBus.activePayload)
    }

    @SuppressLint("InflateParams")
    private fun initSingleOverlayView() {
        if (overlayRoot != null) return
        val inflater = LayoutInflater.from(this)
        val root = inflater.inflate(R.layout.overlay_island, null, false)
        root.visibility = View.GONE

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = computeSafeInsetTop()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        overlayRoot = root
        layoutParams = params
        viewController = IslandViewController(
            context = this,
            rootView = root,
            onVisibilityChanged = { visible -> updateWindowAttachment(visible) },
            onDismissRequested = { payload -> IslandStateBus.dismiss(payload.key) }
        )
    }

    private fun renderPayload(payload: IslandPayload?) {
        val controller = viewController ?: return
        if (payload == null || !IslandPrefs.current.masterEnabled) {
            controller.bind(null)
        } else {
            refreshTopInset()
            controller.bind(payload)
        }
    }

    private fun updateWindowAttachment(shouldAttach: Boolean) {
        val wm = windowManager ?: return
        val root = overlayRoot ?: return
        val params = layoutParams ?: return
        if (shouldAttach && !isWindowAttached) {
            runCatching {
                wm.addView(root, params)
                isWindowAttached = true
            }
        } else if (!shouldAttach && isWindowAttached) {
            runCatching {
                wm.removeViewImmediate(root)
                isWindowAttached = false
            }
        }
    }

    private fun refreshTopInset() {
        val params = layoutParams ?: return
        val insetTop = computeSafeInsetTop()
        if (params.y != insetTop) {
            params.y = insetTop
            if (isWindowAttached) {
                val root = overlayRoot ?: return
                runCatching { windowManager?.updateViewLayout(root, params) }
            }
        }
    }

    private fun computeSafeInsetTop(): Int {
        val wm = windowManager
        val extraGapPx = (4f * resources.displayMetrics.density).toInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val metrics = wm.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
            )
            if (insets.top > 0) return insets.top + extraGapPx
        }
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val statusBarPx = if (resId > 0) resources.getDimensionPixelSize(resId) else (28f * resources.displayMetrics.density).toInt()
        return statusBarPx + extraGapPx
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshTopInset()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally zero work: config subscribes to no accessibility events.
    }

    override fun onInterrupt() {
        viewController?.cancelAllSprings()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_MODERATE) {
            viewController?.pauseAnimations(true)
            IconCache.clear()
            GlassDrawableFactory.clearCache()
        } else if (level <= TRIM_MEMORY_UI_HIDDEN) {
            viewController?.pauseAnimations(false)
        }
    }

    override fun onDestroy() {
        IslandStateBus.removePayloadListener(payloadListener)
        IslandPrefs.removeListener(prefsListener)
        IslandStateBus.setAccessibilityConnected(false)
        viewController?.release()
        updateWindowAttachment(false)
        overlayRoot = null
        viewController = null
        super.onDestroy()
    }
}
