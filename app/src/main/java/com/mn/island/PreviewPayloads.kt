package com.mn.island

import android.content.Intent
import android.net.Uri

/**
 * Interactive preview payloads used strictly when the user taps a preview chip in MainActivity.
 * Never auto-posted on startup.
 */
object PreviewPayloads {
    fun clock(): IslandPayload = IslandPayload(
        key = "preview_clock",
        category = IslandCategory.CLOCK,
        sourcePackage = "com.android.deskclock",
        pillText = "04:18",
        title = "Kitchen Timer",
        subtitle = "Countdown active",
        metricText = "04:18",
        progress = 64,
        primaryAction = IslandAction(label = "Pause", dismissOnClick = false),
        secondaryAction = IslandAction(label = "Dismiss", dismissOnClick = true),
        isPreview = true
    )

    fun recording(): IslandPayload = IslandPayload(
        key = "preview_record",
        category = IslandCategory.RECORDING,
        sourcePackage = "com.android.systemui",
        pillText = "01:42",
        title = "Screen Recording",
        subtitle = "120Hz capture · Internal audio",
        metricText = "REC",
        showWaveform = true,
        primaryAction = IslandAction(label = "Stop", dismissOnClick = true),
        secondaryAction = IslandAction(label = "Dismiss", dismissOnClick = true),
        isPreview = true
    )

    fun media(): IslandPayload = IslandPayload(
        key = "preview_media",
        category = IslandCategory.MEDIA,
        sourcePackage = "com.spotify.music",
        pillText = "Midnight",
        title = "Midnight Glass",
        subtitle = "Ambient Session · 01:28 / 03:45",
        progress = 41,
        showWaveform = true,
        primaryAction = IslandAction(label = "Pause", dismissOnClick = false),
        secondaryAction = IslandAction(label = "Open", dismissOnClick = true),
        isPreview = true
    )

    fun nav(): IslandPayload = IslandPayload(
        key = "preview_nav",
        category = IslandCategory.NAV,
        sourcePackage = "com.google.android.apps.maps",
        pillText = "12 min",
        title = "Turn right · MG Road",
        subtitle = "4.2 km · Arrives 08:42",
        metricText = "12 min",
        progress = 55,
        primaryAction = IslandAction(label = "Open", dismissOnClick = true),
        secondaryAction = IslandAction(label = "Dismiss", dismissOnClick = true),
        isPreview = true
    )

    fun copyGo(): IslandPayload {
        val sampleUrl = "https://developer.android.com"
        return IslandPayload(
            key = "preview_copy_go",
            category = IslandCategory.COPY_GO,
            sourcePackage = "com.android.clipboard",
            pillText = "developer.and",
            title = "Open Link",
            subtitle = sampleUrl,
            copyGoType = CopyGoType.URL,
            launchIntent = Intent(Intent.ACTION_VIEW, Uri.parse(sampleUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            primaryAction = IslandAction(
                label = "Open",
                fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(sampleUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
                dismissOnClick = true
            ),
            secondaryAction = IslandAction(
                label = "Copy",
                copyText = sampleUrl,
                dismissOnClick = true
            ),
            isPreview = true
        )
    }

    fun generic(): IslandPayload = IslandPayload(
        key = "preview_generic",
        category = IslandCategory.GENERIC,
        sourcePackage = "com.android.messaging",
        pillText = "Message",
        title = "Alex",
        subtitle = "See you near the metro at 6",
        useEmeraldDot = true,
        primaryAction = IslandAction(label = "Open", dismissOnClick = true),
        secondaryAction = IslandAction(label = "Dismiss", dismissOnClick = true),
        isPreview = true
    )
}
