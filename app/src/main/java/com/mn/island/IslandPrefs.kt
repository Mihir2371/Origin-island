package com.mn.island

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Immutable in-memory snapshot of all Island toggle states.
 * Updated strictly on change events—zero polling overhead.
 */
data class IslandPrefsSnapshot(
    val masterEnabled: Boolean = true,
    val clockEnabled: Boolean = true,
    val recordingEnabled: Boolean = true,
    val mediaEnabled: Boolean = true,
    val navEnabled: Boolean = true,
    val copyGoEnabled: Boolean = true,
    val copyGoPhone: Boolean = true,
    val copyGoUrl: Boolean = true,
    val copyGoMeeting: Boolean = true,
    val genericEnabled: Boolean = false,
    val gesturesEnabled: Boolean = true,
    val springAnimationsEnabled: Boolean = true,
    val copyGoAutoDismiss: Boolean = true
) {
    fun isCategoryEnabled(category: IslandCategory): Boolean {
        if (!masterEnabled) return false
        return when (category) {
            IslandCategory.CLOCK -> clockEnabled
            IslandCategory.RECORDING -> recordingEnabled
            IslandCategory.MEDIA -> mediaEnabled
            IslandCategory.NAV -> navEnabled
            IslandCategory.COPY_GO -> copyGoEnabled && (copyGoPhone || copyGoUrl || copyGoMeeting)
            IslandCategory.GENERIC -> genericEnabled
        }
    }

    fun isCopyGoTypeEnabled(type: CopyGoType): Boolean {
        if (!masterEnabled || !copyGoEnabled) return false
        return when (type) {
            CopyGoType.PHONE -> copyGoPhone
            CopyGoType.URL -> copyGoUrl
            CopyGoType.MEETING -> copyGoMeeting
        }
    }
}

/**
 * Lightweight SharedPreferences wrapper observed in-memory with zero polling.
 */
object IslandPrefs {
    private const val PREFS_NAME = "island_prefs"

    const val KEY_MASTER = "master_enabled"
    const val KEY_CLOCK = "clock_enabled"
    const val KEY_RECORDING = "recording_enabled"
    const val KEY_MEDIA = "media_enabled"
    const val KEY_NAV = "nav_enabled"
    const val KEY_COPY_GO = "copy_go_enabled"
    const val KEY_COPY_GO_PHONE = "copy_go_phone"
    const val KEY_COPY_GO_URL = "copy_go_url"
    const val KEY_COPY_GO_MEETING = "copy_go_meeting"
    const val KEY_GENERIC = "generic_enabled"
    const val KEY_GESTURES = "gestures_enabled"
    const val KEY_SPRING_ANIMATIONS = "spring_animations_enabled"
    const val KEY_COPY_GO_AUTO_DISMISS = "copy_go_auto_dismiss"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    var current: IslandPrefsSnapshot = IslandPrefsSnapshot()
        private set

    private val listeners = CopyOnWriteArraySet<(IslandPrefsSnapshot) -> Unit>()

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { sp, _ ->
        val updated = readSnapshot(sp)
        current = updated
        listeners.forEach { it(updated) }
    }

    fun init(context: Context) {
        if (prefs != null) return
        val appCtx = context.applicationContext
        val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        current = readSnapshot(sp)
        sp.registerOnSharedPreferenceChangeListener(prefListener)
    }

    fun setBoolean(key: String, value: Boolean) {
        val sp = prefs ?: return
        sp.edit().putBoolean(key, value).apply()
        // Update synchronously for instant-apply UX before async callback arrives
        val updated = readSnapshot(sp)
        if (updated != current) {
            current = updated
            listeners.forEach { it(updated) }
        }
    }

    fun addListener(listener: (IslandPrefsSnapshot) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (IslandPrefsSnapshot) -> Unit) {
        listeners.remove(listener)
    }

    private fun readSnapshot(sp: SharedPreferences): IslandPrefsSnapshot {
        return IslandPrefsSnapshot(
            masterEnabled = sp.getBoolean(KEY_MASTER, true),
            clockEnabled = sp.getBoolean(KEY_CLOCK, true),
            recordingEnabled = sp.getBoolean(KEY_RECORDING, true),
            mediaEnabled = sp.getBoolean(KEY_MEDIA, true),
            navEnabled = sp.getBoolean(KEY_NAV, true),
            copyGoEnabled = sp.getBoolean(KEY_COPY_GO, true),
            copyGoPhone = sp.getBoolean(KEY_COPY_GO_PHONE, true),
            copyGoUrl = sp.getBoolean(KEY_COPY_GO_URL, true),
            copyGoMeeting = sp.getBoolean(KEY_COPY_GO_MEETING, true),
            genericEnabled = sp.getBoolean(KEY_GENERIC, false),
            gesturesEnabled = sp.getBoolean(KEY_GESTURES, true),
            springAnimationsEnabled = sp.getBoolean(KEY_SPRING_ANIMATIONS, true),
            copyGoAutoDismiss = sp.getBoolean(KEY_COPY_GO_AUTO_DISMISS, true)
        )
    }
}
