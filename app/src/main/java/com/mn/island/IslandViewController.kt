package com.mn.island

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs

/**
 * Controls a single reusable inflated overlay_island.xml hierarchy.
 * Never recreates views per notification.
 * Supports interruptible 120Hz SpringAnimation (damping ~0.75) with instant fallback toggle.
 */
class IslandViewController(
    private val context: Context,
    val rootView: View,
    private val onVisibilityChanged: ((Boolean) -> Unit)? = null,
    private val onDismissRequested: ((IslandPayload) -> Unit)? = null
) {
    private val collapsedTouchZone: FrameLayout = rootView.findViewById(R.id.collapsed_touch_zone)
    private val collapsedPill: LinearLayout = rootView.findViewById(R.id.collapsed_pill)
    private val collapsedIcon: ImageView = rootView.findViewById(R.id.collapsed_icon)
    private val collapsedText: TextView = rootView.findViewById(R.id.collapsed_text)
    private val collapsedDot: View = rootView.findViewById(R.id.collapsed_dot)
    private val collapsedWaveform: ImageView = rootView.findViewById(R.id.collapsed_waveform)

    private val expandedCard: LinearLayout = rootView.findViewById(R.id.expanded_card)
    private val expandedIconBg: FrameLayout = rootView.findViewById(R.id.expanded_icon_bg)
    private val expandedIcon: ImageView = rootView.findViewById(R.id.expanded_icon)
    private val expandedTitle: TextView = rootView.findViewById(R.id.expanded_title)
    private val expandedSubtitle: TextView = rootView.findViewById(R.id.expanded_subtitle)
    private val expandedMetric: TextView = rootView.findViewById(R.id.expanded_metric)
    private val expandedProgress: ProgressBar = rootView.findViewById(R.id.expanded_progress)
    private val actionPrimary: TextView = rootView.findViewById(R.id.action_primary)
    private val actionSecondary: TextView = rootView.findViewById(R.id.action_secondary)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val density = context.resources.displayMetrics.density
    private val dismissThresholdPx = 72f * density
    private val collapseUpThresholdPx = 42f * density

    private var currentPayload: IslandPayload? = null
    private var isExpanded: Boolean = false
    private var animationsPausedForMemory: Boolean = false

    private var activeScaleX: SpringAnimation? = null
    private var activeScaleY: SpringAnimation? = null
    private var activeAlpha: SpringAnimation? = null
    private var activeTransX: SpringAnimation? = null
    private var activeTransY: SpringAnimation? = null

    init {
        attachGestures(collapsedTouchZone, isExpandedTarget = false)
        attachGestures(expandedCard, isExpandedTarget = true)
        actionPrimary.setOnClickListener { executeAction(currentPayload?.primaryAction) }
        actionSecondary.setOnClickListener { executeAction(currentPayload?.secondaryAction) }
    }

    fun bind(payload: IslandPayload?) {
        if (payload == null) {
            currentPayload = null
            isExpanded = false
            cancelAllSprings()
            collapsedTouchZone.visibility = View.GONE
            expandedCard.visibility = View.GONE
            rootView.visibility = View.GONE
            onVisibilityChanged?.invoke(false)
            return
        }

        val isNewKey = currentPayload?.key != payload.key
        currentPayload = payload
        if (isNewKey) {
            isExpanded = false
        }

        val accent = GlassDrawableFactory.accentColor(context, payload)
        val iconRes = GlassDrawableFactory.iconRes(payload)

        // Uniform collapsed pill styling
        collapsedPill.background = GlassDrawableFactory.surface(
            context = context,
            accent = accent,
            cornerRadiusDp = 999f,
            expanded = false
        )
        collapsedIcon.setImageResource(iconRes)
        collapsedIcon.imageTintList = ColorStateList.valueOf(accent)
        collapsedText.text = payload.pillText

        if (payload.showWaveform) {
            collapsedDot.visibility = View.GONE
            collapsedWaveform.visibility = View.VISIBLE
            collapsedWaveform.imageTintList = ColorStateList.valueOf(accent)
        } else {
            collapsedWaveform.visibility = View.GONE
            collapsedDot.visibility = View.VISIBLE
            val dotDrawable = (collapsedDot.background as? GradientDrawable)?.mutate() as? GradientDrawable
            if (dotDrawable != null) {
                dotDrawable.setColor(accent)
                collapsedDot.background = dotDrawable
            } else {
                collapsedDot.backgroundTintList = ColorStateList.valueOf(accent)
            }
        }

        // Uniform expanded card styling
        expandedCard.background = GlassDrawableFactory.surface(
            context = context,
            accent = accent,
            cornerRadiusDp = 28f,
            expanded = true
        )
        expandedIconBg.background = GlassDrawableFactory.iconChipBackground(accent)
        expandedIcon.setImageResource(iconRes)
        expandedIcon.imageTintList = ColorStateList.valueOf(accent)
        expandedTitle.text = payload.title
        expandedSubtitle.text = payload.subtitle

        if (payload.metricText.isNotEmpty()) {
            expandedMetric.visibility = View.VISIBLE
            expandedMetric.text = payload.metricText
            expandedMetric.setTextColor(accent)
        } else {
            expandedMetric.visibility = View.GONE
        }

        if (payload.progress in 0..100) {
            expandedProgress.visibility = View.VISIBLE
            expandedProgress.progress = payload.progress
            expandedProgress.progressTintList = ColorStateList.valueOf(accent)
        } else {
            expandedProgress.visibility = View.GONE
        }

        val primary = payload.primaryAction
        if (primary != null) {
            actionPrimary.visibility = View.VISIBLE
            actionPrimary.text = primary.label
            actionPrimary.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        } else {
            actionPrimary.visibility = View.GONE
        }

        val secondary = payload.secondaryAction
        if (secondary != null) {
            actionSecondary.visibility = View.VISIBLE
            actionSecondary.text = secondary.label
        } else {
            actionSecondary.visibility = View.GONE
        }

        val wasHidden = rootView.visibility != View.VISIBLE
        rootView.visibility = View.VISIBLE
        onVisibilityChanged?.invoke(true)
        applyExpansionState(expanded = isExpanded, animate = wasHidden && isNewKey)
    }

    fun setExpanded(expanded: Boolean) {
        if (currentPayload == null) return
        if (expanded) {
            IslandStateBus.cancelCopyGoAutoDismiss()
        }
        isExpanded = expanded
        applyExpansionState(expanded = expanded, animate = true)
    }

    fun pauseAnimations(paused: Boolean) {
        animationsPausedForMemory = paused
        if (paused) cancelAllSprings()
    }

    private fun shouldAnimate(): Boolean {
        return !animationsPausedForMemory && IslandPrefs.current.springAnimationsEnabled
    }

    private fun applyExpansionState(expanded: Boolean, animate: Boolean) {
        cancelAllSprings()
        val targetView: View = if (expanded) expandedCard else collapsedTouchZone
        val hiddenView: View = if (expanded) collapsedTouchZone else expandedCard

        hiddenView.visibility = View.GONE
        targetView.visibility = View.VISIBLE
        targetView.translationX = 0f
        targetView.translationY = 0f

        if (!animate || !shouldAnimate()) {
            targetView.scaleX = 1f
            targetView.scaleY = 1f
            targetView.alpha = 1f
            return
        }

        targetView.scaleX = if (expanded) 0.86f else 1.08f
        targetView.scaleY = if (expanded) 0.72f else 1.12f
        targetView.alpha = 0.65f

        activeScaleX = createSpring(targetView, DynamicAnimation.SCALE_X, 1f, 0.75f, 520f)
        activeScaleY = createSpring(targetView, DynamicAnimation.SCALE_Y, 1f, 0.75f, 520f)
        activeAlpha = createSpring(targetView, DynamicAnimation.ALPHA, 1f, 0.90f, 680f)
        activeScaleX?.start()
        activeScaleY?.start()
        activeAlpha?.start()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachGestures(target: View, isExpandedTarget: Boolean) {
        var downX = 0f
        var downY = 0f
        var dragging = false
        var longPressed = false

        val longPressRunnable = Runnable {
            if (!IslandPrefs.current.gesturesEnabled) return@Runnable
            longPressed = true
            launchSourceApp(currentPayload)
        }

        target.setOnTouchListener { v, event ->
            val gesturesOn = IslandPrefs.current.gesturesEnabled
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelAllSprings()
                    downX = event.rawX
                    downY = event.rawY
                    dragging = false
                    longPressed = false
                    if (gesturesOn) {
                        mainHandler.postDelayed(longPressRunnable, longPressTimeout)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        mainHandler.removeCallbacks(longPressRunnable)
                    }
                    if (dragging && gesturesOn) {
                        if (abs(dx) >= abs(dy)) {
                            v.translationX = dx * 0.85f
                        } else if (isExpandedTarget && dy < 0f) {
                            v.translationY = dy * 0.65f
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY

                    if (!longPressed) {
                        if (!dragging) {
                            // Single tap: expand/collapse (always works even for Copy & Go chip)
                            if (gesturesOn || currentPayload?.category == IslandCategory.COPY_GO) {
                                setExpanded(!isExpanded)
                            }
                        } else if (gesturesOn && abs(dx) > dismissThresholdPx) {
                            dismissWithMotion(v, direction = if (dx >= 0f) 1f else -1f)
                        } else if (gesturesOn && isExpandedTarget && dy < -collapseUpThresholdPx) {
                            setExpanded(false)
                        } else {
                            snapBack(v)
                        }
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    snapBack(v)
                    true
                }

                else -> false
            }
        }
    }

    private fun snapBack(view: View) {
        if (!shouldAnimate()) {
            view.translationX = 0f
            view.translationY = 0f
            return
        }
        activeTransX = createSpring(view, DynamicAnimation.TRANSLATION_X, 0f, 0.75f, 520f)
        activeTransY = createSpring(view, DynamicAnimation.TRANSLATION_Y, 0f, 0.75f, 520f)
        activeTransX?.start()
        activeTransY?.start()
    }

    private fun dismissWithMotion(view: View, direction: Float) {
        val payload = currentPayload ?: return
        if (!shouldAnimate()) {
            view.translationX = 0f
            onDismissRequested?.invoke(payload) ?: IslandStateBus.dismiss(payload.key)
            return
        }
        val targetX = direction * (220f * density)
        activeTransX = createSpring(view, DynamicAnimation.TRANSLATION_X, targetX, 0.90f, 650f)
            .addEndListener { _, canceled, _, _ ->
                if (!canceled) {
                    view.translationX = 0f
                    onDismissRequested?.invoke(payload) ?: IslandStateBus.dismiss(payload.key)
                }
            }
        activeTransX?.start()
    }

    private fun executeAction(action: IslandAction?) {
        val payload = currentPayload ?: return
        if (action == null) return

        IslandStateBus.cancelCopyGoAutoDismiss()
        if (action.copyText != null) {
            val cm = context.getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("Island", action.copyText))
            Toast.makeText(context, R.string.toast_copied_payload, Toast.LENGTH_SHORT).show()
        } else if (action.pendingIntent != null) {
            runCatching { action.pendingIntent.send() }
        } else if (action.fallbackIntent != null) {
            runCatching { context.startActivity(action.fallbackIntent) }
        }

        if (action.dismissOnClick) {
            onDismissRequested?.invoke(payload) ?: IslandStateBus.dismiss(payload.key)
        }
    }

    private fun launchSourceApp(payload: IslandPayload?) {
        if (payload == null) return
        IslandStateBus.cancelCopyGoAutoDismiss()
        val sent = payload.contentIntent?.let { pi ->
            runCatching { pi.send() }.isSuccess
        } ?: false
        if (sent) return

        val intent = payload.launchIntent
            ?: context.packageManager.getLaunchIntentForPackage(payload.sourcePackage)
                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (intent != null) {
            runCatching { context.startActivity(intent) }
        }
    }

    private fun createSpring(
        view: View,
        property: DynamicAnimation.ViewProperty,
        finalValue: Float,
        dampingRatio: Float,
        stiffness: Float
    ): SpringAnimation {
        return SpringAnimation(view, property, finalValue).apply {
            spring = SpringForce(finalValue).apply {
                this.dampingRatio = dampingRatio
                this.stiffness = stiffness
            }
        }
    }

    fun cancelAllSprings() {
        activeScaleX?.cancel(); activeScaleX = null
        activeScaleY?.cancel(); activeScaleY = null
        activeAlpha?.cancel(); activeAlpha = null
        activeTransX?.cancel(); activeTransX = null
        activeTransY?.cancel(); activeTransY = null
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        cancelAllSprings()
    }
}
