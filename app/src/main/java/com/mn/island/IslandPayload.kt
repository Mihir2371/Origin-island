package com.mn.island

import android.app.PendingIntent
import android.content.Intent

enum class IslandCategory(val priority: Int) {
    RECORDING(5),
    CLOCK(4),
    NAV(3),
    COPY_GO(3),
    MEDIA(2),
    GENERIC(1)
}

enum class CopyGoType {
    PHONE,
    URL,
    MEETING
}

data class IslandAction(
    val label: String,
    val pendingIntent: PendingIntent? = null,
    val fallbackIntent: Intent? = null,
    val copyText: String? = null,
    val dismissOnClick: Boolean = false
)

/**
 * Unified immutable payload rendered by the single reusable obsidian-glass overlay template.
 * All categories share identical geometry and typography; only icon, tint, text, and actions vary.
 */
data class IslandPayload(
    val key: String,
    val category: IslandCategory,
    val sourcePackage: String,
    val pillText: String,
    val title: String,
    val subtitle: String,
    val metricText: String = "",
    val progress: Int = -1, // 0..100, negative hides bar
    val showWaveform: Boolean = false,
    val useEmeraldDot: Boolean = false,
    val copyGoType: CopyGoType? = null,
    val contentIntent: PendingIntent? = null,
    val launchIntent: Intent? = null,
    val primaryAction: IslandAction? = null,
    val secondaryAction: IslandAction? = null,
    val isPreview: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
) {
    /**
     * Compact fingerprint for zero-allocation-friendly deduplication.
     * Excludes timestampMs so identical updates never trigger a view bind or spring kick.
     */
    fun dedupKey(): String {
        return "$key|${category.name}|$pillText|$title|$subtitle|$metricText|$progress|$showWaveform|$useEmeraldDot"
    }
}
