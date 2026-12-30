package com.mn.island

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import java.util.Locale
import java.util.regex.Pattern

/**
 * Stateless normalizer converting StatusBarNotifications into unified IslandPayloads.
 * Immediately returns null when a feature toggle in IslandPrefs is disabled so disabled
 * features do zero parsing or allocation.
 */
object PayloadParser {
    private val CLOCK_PACKAGES = setOf(
        "com.google.android.deskclock",
        "com.android.deskclock",
        "com.vivo.alarmclock",
        "com.bbk.clock",
        "com.sec.android.app.clockpackage"
    )
    private val NAV_PACKAGES = setOf(
        "com.google.android.apps.maps",
        "com.waze",
        "com.google.android.apps.navlite"
    )
    private val RECORDER_PACKAGES = setOf(
        "com.android.soundrecorder",
        "com.vivo.soundrecorder",
        "com.google.android.apps.recorder"
    )

    private val URL_PATTERN = Pattern.compile("(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)")
    private val PHONE_PATTERN = Pattern.compile("(\\+?\\d[\\d\\s\\-().]{6,15}\\d)")
    private val MEETING_KEYWORDS = listOf(
        "meet.google.com", "zoom.us", "teams.microsoft.com",
        "meeting", "calendar", "event", "invite", "standup", "pm ", "am "
    )
    private val ETA_PATTERN = Pattern.compile("(\\d+\\s?(?:min|hr|h|m))", Pattern.CASE_INSENSITIVE)

    fun parseNotification(context: Context, sbn: StatusBarNotification): IslandPayload? {
        val prefs = IslandPrefs.current
        if (!prefs.masterEnabled) return null

        val notif = sbn.notification ?: return null
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null
        val pkg = sbn.packageName ?: return null
        if (pkg == context.packageName) return null

        val extras = notif.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val category = notif.category.orEmpty()

        // 1. Audio & Screen Recording (highest live priority)
        if (isRecordingNotification(pkg, title, text)) {
            if (!prefs.recordingEnabled) return null
            val elapsed = formatElapsed(notif.`when`, extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
            return buildNotificationPayload(
                sbn = sbn,
                category = IslandCategory.RECORDING,
                pillText = elapsed.ifEmpty { "REC" },
                title = title.ifEmpty { "Recording" },
                subtitle = text.ifEmpty { "Live capture active" },
                metricText = elapsed,
                showWaveform = true,
                useEmeraldDot = false
            )
        }

        // 2. Clock (timers, stopwatches, snoozed alarms)
        if (isClockNotification(pkg, category, title, text)) {
            if (!prefs.clockEnabled) return null
            val remaining = extractTimerText(notif.`when`, title, text, subText)
            return buildNotificationPayload(
                sbn = sbn,
                category = IslandCategory.CLOCK,
                pillText = remaining.ifEmpty { title.take(10).ifEmpty { "Timer" } },
                title = title.ifEmpty { "Timer" },
                subtitle = text.ifEmpty { subText.ifEmpty { "Clock active" } },
                metricText = remaining,
                progress = extractProgress(extras)
            )
        }

        // 3. Navigation / Commute ETA
        if (isNavNotification(pkg, category)) {
            if (!prefs.navEnabled) return null
            val eta = extractEta("$title $text $subText")
            return buildNotificationPayload(
                sbn = sbn,
                category = IslandCategory.NAV,
                pillText = eta.ifEmpty { title.take(12).ifEmpty { "Navigating" } },
                title = title.ifEmpty { "Navigation" },
                subtitle = text.ifEmpty { subText.ifEmpty { "Live route ETA" } },
                metricText = eta,
                progress = extractProgress(extras)
            )
        }

        // 4. Media Playback
        if (isMediaNotification(category, extras)) {
            if (!prefs.mediaEnabled) return null
            return buildNotificationPayload(
                sbn = sbn,
                category = IslandCategory.MEDIA,
                pillText = title.ifEmpty { "Media" }.take(14),
                title = title.ifEmpty { "Now Playing" },
                subtitle = text.ifEmpty { subText.ifEmpty { pkg.substringAfterLast('.') } },
                progress = extractProgress(extras),
                showWaveform = true
            )
        }

        // 5. Copy & Go detection inside notification text
        if (prefs.copyGoEnabled && text.isNotEmpty()) {
            val copyPayload = parseCopyGoText(
                key = "notif_copy_${sbn.key}",
                sourcePackage = pkg,
                rawText = "$title $text".trim(),
                prefs = prefs
            )
            if (copyPayload != null) return copyPayload
        }

        // 6. Generic fallback (strictly skipped when genericEnabled == false)
        if (!prefs.genericEnabled) return null
        if (title.isEmpty() && text.isEmpty()) return null
        return buildNotificationPayload(
            sbn = sbn,
            category = IslandCategory.GENERIC,
            pillText = title.ifEmpty { text }.take(14),
            title = title.ifEmpty { pkg.substringAfterLast('.') },
            subtitle = text.ifEmpty { "New notification" },
            useEmeraldDot = true
        )
    }

    /**
     * Parses clipboard or text payload for Copy & Go chips (Phone, URL, Meeting/Event).
     * Returns null immediately if Copy & Go or the matched sub-type is disabled.
     */
    fun parseCopyGoText(
        key: String,
        sourcePackage: String,
        rawText: String,
        prefs: IslandPrefsSnapshot = IslandPrefs.current
    ): IslandPayload? {
        if (!prefs.masterEnabled || !prefs.copyGoEnabled) return null
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return null

        // URL check
        if (prefs.copyGoUrl) {
            val urlMatcher = URL_PATTERN.matcher(cleaned)
            if (urlMatcher.find()) {
                val url = urlMatcher.group(1) ?: return null
                val host = runCatching { Uri.parse(url).host.orEmpty() }.getOrDefault("")
                    .removePrefix("www.")
                    .ifEmpty { "Link" }
                val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                return IslandPayload(
                    key = key,
                    category = IslandCategory.COPY_GO,
                    sourcePackage = sourcePackage,
                    pillText = host.take(14),
                    title = "Open Link",
                    subtitle = url,
                    copyGoType = CopyGoType.URL,
                    launchIntent = openIntent,
                    primaryAction = IslandAction(
                        label = "Open",
                        fallbackIntent = openIntent,
                        dismissOnClick = true
                    ),
                    secondaryAction = IslandAction(
                        label = "Copy",
                        copyText = url,
                        dismissOnClick = true
                    )
                )
            }
        }

        // Meeting / Event text check
        if (prefs.copyGoMeeting) {
            val lower = cleaned.lowercase(Locale.US)
            if (MEETING_KEYWORDS.any { lower.contains(it) }) {
                return IslandPayload(
                    key = key,
                    category = IslandCategory.COPY_GO,
                    sourcePackage = sourcePackage,
                    pillText = "Event",
                    title = "Meeting Text",
                    subtitle = cleaned.take(64),
                    copyGoType = CopyGoType.MEETING,
                    primaryAction = IslandAction(
                        label = "Copy",
                        copyText = cleaned,
                        dismissOnClick = true
                    ),
                    secondaryAction = IslandAction(
                        label = "Dismiss",
                        dismissOnClick = true
                    )
                )
            }
        }

        // Phone number check
        if (prefs.copyGoPhone) {
            val phoneMatcher = PHONE_PATTERN.matcher(cleaned)
            if (phoneMatcher.find()) {
                val digits = phoneMatcher.group(1)?.trim().orEmpty()
                if (digits.count { it.isDigit() } in 7..15) {
                    val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$digits")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    return IslandPayload(
                        key = key,
                        category = IslandCategory.COPY_GO,
                        sourcePackage = sourcePackage,
                        pillText = digits.take(14),
                        title = "Call Number",
                        subtitle = digits,
                        copyGoType = CopyGoType.PHONE,
                        launchIntent = dialIntent,
                        primaryAction = IslandAction(
                            label = "Call",
                            fallbackIntent = dialIntent,
                            dismissOnClick = true
                        ),
                        secondaryAction = IslandAction(
                            label = "Copy",
                            copyText = digits,
                            dismissOnClick = true
                        )
                    )
                }
            }
        }

        return null
    }

    private fun buildNotificationPayload(
        sbn: StatusBarNotification,
        category: IslandCategory,
        pillText: String,
        title: String,
        subtitle: String,
        metricText: String = "",
        progress: Int = -1,
        showWaveform: Boolean = false,
        useEmeraldDot: Boolean = false
    ): IslandPayload {
        val notif = sbn.notification
        val actions = notif.actions.orEmpty()
        val first = actions.getOrNull(0)
        val second = actions.getOrNull(1)

        val primary = if (first != null && first.title != null) {
            IslandAction(
                label = first.title.toString().take(12),
                pendingIntent = first.actionIntent,
                dismissOnClick = false
            )
        } else {
            IslandAction(
                label = "Open",
                pendingIntent = notif.contentIntent,
                dismissOnClick = true
            )
        }

        val secondary = if (second != null && second.title != null) {
            IslandAction(
                label = second.title.toString().take(12),
                pendingIntent = second.actionIntent,
                dismissOnClick = false
            )
        } else {
            IslandAction(
                label = "Dismiss",
                dismissOnClick = true
            )
        }

        return IslandPayload(
            key = sbn.key,
            category = category,
            sourcePackage = sbn.packageName,
            pillText = pillText,
            title = title,
            subtitle = subtitle,
            metricText = metricText,
            progress = progress,
            showWaveform = showWaveform,
            useEmeraldDot = useEmeraldDot,
            contentIntent = notif.contentIntent,
            primaryAction = primary,
            secondaryAction = secondary
        )
    }

    private fun isRecordingNotification(pkg: String, title: String, text: String): Boolean {
        if (pkg in RECORDER_PACKAGES) return true
        val combined = "$title $text".lowercase(Locale.US)
        return combined.contains("screen record") ||
            combined.contains("recording") ||
            combined.contains("voice memo")
    }

    private fun isClockNotification(
        pkg: String,
        category: String,
        title: String,
        text: String
    ): Boolean {
        if (pkg in CLOCK_PACKAGES) return true
        if (category == Notification.CATEGORY_ALARM || category == Notification.CATEGORY_STOPWATCH) {
            return true
        }
        val combined = "$title $text".lowercase(Locale.US)
        return combined.contains("timer") || combined.contains("stopwatch") || combined.contains("snoozed")
    }

    private fun isNavNotification(pkg: String, category: String): Boolean {
        return pkg in NAV_PACKAGES || category == Notification.CATEGORY_NAVIGATION
    }

    private fun isMediaNotification(category: String, extras: android.os.Bundle): Boolean {
        if (category == Notification.CATEGORY_TRANSPORT) return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        } else {
            @Suppress("DEPRECATION")
            extras.get(Notification.EXTRA_MEDIA_SESSION) != null
        }
    }

    private fun extractProgress(extras: android.os.Bundle): Int {
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val cur = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        if (max <= 0) return -1
        return ((cur * 100L) / max).toInt().coerceIn(0, 100)
    }

    private fun extractTimerText(
        whenMs: Long,
        title: String,
        text: String,
        subText: String
    ): String {
        val colonMatch = Regex("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b").find("$title $text $subText")
        if (colonMatch != null) return colonMatch.value
        val now = System.currentTimeMillis()
        if (whenMs > now) {
            val sec = ((whenMs - now) / 1000L).coerceAtLeast(0L)
            return formatDuration(sec)
        }
        return ""
    }

    private fun extractEta(combined: String): String {
        val matcher = ETA_PATTERN.matcher(combined)
        return if (matcher.find()) matcher.group(1)?.trim().orEmpty() else ""
    }

    private fun formatElapsed(whenMs: Long, showChronometer: Boolean): String {
        if (!showChronometer && whenMs <= 0L) return ""
        val now = System.currentTimeMillis()
        val sec = ((now - whenMs) / 1000L).coerceAtLeast(0L)
        return if (sec > 0L) formatDuration(sec) else "00:00"
    }

    fun formatDuration(totalSeconds: Long): String {
        val hrs = totalSeconds / 3600L
        val mins = (totalSeconds % 3600L) / 60L
        val secs = totalSeconds % 60L
        return if (hrs > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    @Suppress("unused")
    private fun elapsedAnchor(): Long = SystemClock.elapsedRealtime()
}
