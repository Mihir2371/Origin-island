package com.mn.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandLogicUnitTest {

    @Test
    fun prefsSnapshot_gatesCategoriesAndMasterToggle() {
        val masterOff = IslandPrefsSnapshot(masterEnabled = false, clockEnabled = true)
        assertFalse(masterOff.isCategoryEnabled(IslandCategory.CLOCK))
        assertFalse(masterOff.isCopyGoTypeEnabled(CopyGoType.URL))

        val copyOff = IslandPrefsSnapshot(
            masterEnabled = true,
            copyGoEnabled = true,
            copyGoPhone = false,
            copyGoUrl = false,
            copyGoMeeting = false
        )
        assertFalse(copyOff.isCategoryEnabled(IslandCategory.COPY_GO))

        val urlOnly = copyOff.copy(copyGoUrl = true)
        assertTrue(urlOnly.isCategoryEnabled(IslandCategory.COPY_GO))
        assertTrue(urlOnly.isCopyGoTypeEnabled(CopyGoType.URL))
        assertFalse(urlOnly.isCopyGoTypeEnabled(CopyGoType.PHONE))
    }

    @Test
    fun payloadDedupKey_ignoresTimestampButDetectsContentChange() {
        val p1 = IslandPayload(
            key = "k1",
            category = IslandCategory.CLOCK,
            sourcePackage = "com.android.deskclock",
            pillText = "04:18",
            title = "Timer",
            subtitle = "Running",
            metricText = "04:18",
            timestampMs = 1000L
        )
        val p2 = p1.copy(timestampMs = 2000L)
        val p3 = p1.copy(pillText = "04:17", metricText = "04:17", timestampMs = 2000L)

        assertEquals(p1.dedupKey(), p2.dedupKey())
        assertNotEquals(p1.dedupKey(), p3.dedupKey())
    }

    @Test
    fun formatDuration_formatsMinutesAndHoursWithLeadingZeros() {
        assertEquals("00:09", PayloadParser.formatDuration(9))
        assertEquals("04:18", PayloadParser.formatDuration(258))
        assertEquals("1:02:05", PayloadParser.formatDuration(3725))
    }

    @Test
    fun copyGoParser_respectsDisabledToggles() {
        val disabled = IslandPrefsSnapshot(copyGoEnabled = false)
        assertNull(
            PayloadParser.parseCopyGoText(
                key = "k",
                sourcePackage = "pkg",
                rawText = "https://example.com",
                prefs = disabled
            )
        )
        val phoneOff = IslandPrefsSnapshot(copyGoEnabled = true, copyGoPhone = false)
        assertNull(
            PayloadParser.parseCopyGoText(
                key = "k2",
                sourcePackage = "pkg",
                rawText = "+91 98765 43210",
                prefs = phoneOff
            )
        )
    }

    @Test
    fun copyGoParser_detectsMeetingText() {
        val payload = PayloadParser.parseCopyGoText(
            key = "meet1",
            sourcePackage = "pkg",
            rawText = "Team standup meeting at 10:30 AM",
            prefs = IslandPrefsSnapshot(copyGoEnabled = true, copyGoMeeting = true)
        )
        assertEquals(IslandCategory.COPY_GO, payload?.category)
        assertEquals(CopyGoType.MEETING, payload?.copyGoType)
    }
}
