package com.mn.island

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import androidx.core.content.ContextCompat

/**
 * Generates and caches layered zero-blur obsidian-glass drawables:
 * #E80D0F12 fill + 1dp top-to-bottom specular border (#38FFFFFF -> #0DFFFFFF)
 * softly tinted on the rim by the active category accent.
 */
object GlassDrawableFactory {
    private val cache = HashMap<String, LayerDrawable>(16)

    fun accentColor(context: Context, payload: IslandPayload): Int {
        val resId = when (payload.category) {
            IslandCategory.CLOCK -> R.color.accent_clock
            IslandCategory.RECORDING ->
                if (payload.useEmeraldDot) R.color.accent_emerald else R.color.accent_record_crimson
            IslandCategory.MEDIA -> R.color.accent_violet
            IslandCategory.NAV -> R.color.accent_cyan
            IslandCategory.COPY_GO -> R.color.accent_cyan
            IslandCategory.GENERIC ->
                if (payload.useEmeraldDot) R.color.accent_emerald else R.color.accent_generic
        }
        return ContextCompat.getColor(context, resId)
    }

    fun iconRes(payload: IslandPayload): Int = when (payload.category) {
        IslandCategory.CLOCK -> R.drawable.ic_clock
        IslandCategory.RECORDING -> R.drawable.ic_record
        IslandCategory.MEDIA -> R.drawable.ic_media
        IslandCategory.NAV -> R.drawable.ic_nav
        IslandCategory.COPY_GO -> R.drawable.ic_copy_go
        IslandCategory.GENERIC -> R.drawable.ic_notif
    }

    fun surface(
        context: Context,
        accent: Int,
        cornerRadiusDp: Float,
        expanded: Boolean
    ): Drawable {
        val key = "$accent:$cornerRadiusDp:$expanded"
        cache[key]?.let { return it }

        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val insetPx = (1f * density).toInt().coerceAtLeast(1)

        // Blend top specular highlight slightly with category accent for crisp obsidian rim feel
        val rimTop = blendArgb(0x38FFFFFF, (accent and 0x00FFFFFF) or 0x55000000, 0.35f)
        val rimBottom = 0x0DFFFFFF

        val border = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(rimTop, rimBottom)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
        }

        val fill = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = (radiusPx - insetPx).coerceAtLeast(0f)
            setColor(ContextCompat.getColor(context, R.color.glass_fill))
        }

        val layer = LayerDrawable(arrayOf(border, fill)).apply {
            setLayerInset(1, insetPx, insetPx, insetPx, insetPx)
        }
        cache[key] = layer
        return layer
    }

    fun iconChipBackground(accent: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor((accent and 0x00FFFFFF) or 0x26000000)
            setStroke(1, (accent and 0x00FFFFFF) or 0x44000000)
        }
    }

    private fun blendArgb(base: Int, tint: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val a = (Color.alpha(base) * inv + Color.alpha(tint) * ratio).toInt().coerceIn(0, 255)
        val r = (Color.red(base) * inv + Color.red(tint) * ratio).toInt().coerceIn(0, 255)
        val g = (Color.green(base) * inv + Color.green(tint) * ratio).toInt().coerceIn(0, 255)
        val b = (Color.blue(base) * inv + Color.blue(tint) * ratio).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }

    fun clearCache() {
        cache.clear()
    }
}
