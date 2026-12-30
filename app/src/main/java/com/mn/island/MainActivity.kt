package com.mn.island

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat

/**
 * Ultra-lightweight pure XML control screen sharing the exact obsidian-glass aesthetic.
 * Zero Jetpack Compose, zero AppCompat, zero Material Components bloat.
 */
class MainActivity : Activity() {

    private lateinit var headerBadge: TextView
    private lateinit var masterSwitch: Switch
    private lateinit var healthRowsContainer: LinearLayout
    private lateinit var inlinePreviewController: IslandViewController
    private val toggleSwitches = HashMap<String, Switch>(14)
    private var suppressSwitchCallbacks = false

    private val statusListener: () -> Unit = { refreshHealth() }
    private val prefsListener: (IslandPrefsSnapshot) -> Unit = { snapshot ->
        syncHeaderAndSwitches(snapshot)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        IslandPrefs.init(this)
        setContentView(R.layout.activity_main)
        applyEdgeToEdgeInsets()

        // Ensure silent specialUse foreground service is running while master is enabled
        if (IslandPrefs.current.masterEnabled) {
            IslandForegroundService.start(this)
        }
        requestPostNotificationsIfNeeded()

        headerBadge = findViewById(R.id.header_status_badge)
        masterSwitch = findViewById(R.id.switch_master)
        healthRowsContainer = findViewById(R.id.health_rows_container)

        val inlineIslandView = findViewById<View>(R.id.inline_island)
        inlinePreviewController = IslandViewController(
            context = this,
            rootView = inlineIslandView,
            onDismissRequested = { payload ->
                inlinePreviewController.bind(null)
                IslandStateBus.dismiss(payload.key)
            }
        )

        setupMasterToggle()
        setupPreviewButtons()
        setupHealthButtons()
        buildToggleSections()

        // Render initial uniform Clock capsule in the inline preview stage
        inlinePreviewController.bind(PreviewPayloads.clock())
        syncHeaderAndSwitches(IslandPrefs.current)
        refreshHealth()
    }

    override fun onStart() {
        super.onStart()
        IslandStateBus.addStatusListener(statusListener)
        IslandPrefs.addListener(prefsListener)
    }

    override fun onResume() {
        super.onResume()
        refreshHealth()
        checkForegroundClipboardForCopyGo()
    }

    override fun onStop() {
        IslandStateBus.removeStatusListener(statusListener)
        IslandPrefs.removeListener(prefsListener)
        super.onStop()
    }

    override fun onDestroy() {
        inlinePreviewController.release()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun applyEdgeToEdgeInsets() {
        val scroll = findViewById<ScrollView>(R.id.main_scroll)
        val container = findViewById<LinearLayout>(R.id.main_container)
        val density = resources.displayMetrics.density
        val baseHoriz = (16f * density).toInt()
        val baseTop = (12f * density).toInt()
        val baseBottom = (32f * density).toInt()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener { _, insets ->
                val sysBars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                container.setPadding(
                    baseHoriz + sysBars.left,
                    baseTop + sysBars.top,
                    baseHoriz + sysBars.right,
                    baseBottom + sysBars.bottom
                )
                insets
            }
        } else {
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            scroll.setOnApplyWindowInsetsListener { _, insets ->
                container.setPadding(
                    baseHoriz + insets.systemWindowInsetLeft,
                    baseTop + insets.systemWindowInsetTop,
                    baseHoriz + insets.systemWindowInsetRight,
                    baseBottom + insets.systemWindowInsetBottom
                )
                insets
            }
        }
    }

    private fun setupMasterToggle() {
        masterSwitch.isChecked = IslandPrefs.current.masterEnabled
        masterSwitch.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallbacks) return@setOnCheckedChangeListener
            IslandPrefs.setBoolean(IslandPrefs.KEY_MASTER, checked)
            if (checked) {
                IslandForegroundService.start(this)
            } else {
                inlinePreviewController.bind(null)
                IslandStateBus.dismiss()
                IslandForegroundService.stop(this)
            }
            refreshHealth()
        }
    }

    private fun setupPreviewButtons() {
        bindPreviewButton(R.id.btn_preview_clock) { PreviewPayloads.clock() }
        bindPreviewButton(R.id.btn_preview_record) { PreviewPayloads.recording() }
        bindPreviewButton(R.id.btn_preview_media) { PreviewPayloads.media() }
        bindPreviewButton(R.id.btn_preview_nav) { PreviewPayloads.nav() }
        bindPreviewButton(R.id.btn_preview_copy) { PreviewPayloads.copyGo() }
        bindPreviewButton(R.id.btn_preview_generic) { PreviewPayloads.generic() }
    }

    private fun bindPreviewButton(viewId: Int, factory: () -> IslandPayload) {
        findViewById<TextView>(viewId).setOnClickListener {
            val payload = factory()
            if (!IslandPrefs.current.masterEnabled) {
                Toast.makeText(this, R.string.toast_feature_disabled, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            inlinePreviewController.bind(payload)
            if (IslandStateBus.accessibilityConnected) {
                IslandStateBus.post(payload, immediate = true)
            } else {
                Toast.makeText(this, R.string.toast_inline_preview, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun setupHealthButtons() {
        findViewById<TextView>(R.id.btn_open_a11y).setOnClickListener {
            runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        findViewById<TextView>(R.id.btn_open_notif).setOnClickListener {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        }
        findViewById<ImageButton>(R.id.btn_refresh_health).setOnClickListener {
            refreshHealth()
        }
        findViewById<TextView>(R.id.btn_copy_adb).setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("Island ADB", "sh scripts/grant_adb.sh"))
            Toast.makeText(this, R.string.toast_adb_copied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildToggleSections() {
        val inflater = LayoutInflater.from(this)

        // Capsule Modules
        val modules = findViewById<LinearLayout>(R.id.modules_container)
        addToggleRow(
            inflater, modules, IslandPrefs.KEY_CLOCK,
            R.drawable.ic_clock, R.color.accent_clock,
            R.string.toggle_clock_title, R.string.toggle_clock_sub
        )
        addDivider(modules)
        addToggleRow(
            inflater, modules, IslandPrefs.KEY_RECORDING,
            R.drawable.ic_record, R.color.accent_record_crimson,
            R.string.toggle_record_title, R.string.toggle_record_sub
        )
        addDivider(modules)
        addToggleRow(
            inflater, modules, IslandPrefs.KEY_MEDIA,
            R.drawable.ic_media, R.color.accent_violet,
            R.string.toggle_media_title, R.string.toggle_media_sub
        )
        addDivider(modules)
        addToggleRow(
            inflater, modules, IslandPrefs.KEY_NAV,
            R.drawable.ic_nav, R.color.accent_cyan,
            R.string.toggle_nav_title, R.string.toggle_nav_sub
        )
        addDivider(modules)
        addToggleRow(
            inflater, modules, IslandPrefs.KEY_GENERIC,
            R.drawable.ic_notif, R.color.accent_generic,
            R.string.toggle_generic_title, R.string.toggle_generic_sub
        )

        // Copy & Go Section
        val copyGo = findViewById<LinearLayout>(R.id.copygo_container)
        addToggleRow(
            inflater, copyGo, IslandPrefs.KEY_COPY_GO,
            R.drawable.ic_copy_go, R.color.accent_cyan,
            R.string.toggle_copygo_title, R.string.toggle_copygo_sub
        )
        addDivider(copyGo)
        addToggleRow(
            inflater, copyGo, IslandPrefs.KEY_COPY_GO_PHONE,
            R.drawable.ic_copy_go, R.color.accent_cyan,
            R.string.toggle_copygo_phone_title, R.string.toggle_copygo_phone_sub
        )
        addDivider(copyGo)
        addToggleRow(
            inflater, copyGo, IslandPrefs.KEY_COPY_GO_URL,
            R.drawable.ic_copy_go, R.color.accent_cyan,
            R.string.toggle_copygo_url_title, R.string.toggle_copygo_url_sub
        )
        addDivider(copyGo)
        addToggleRow(
            inflater, copyGo, IslandPrefs.KEY_COPY_GO_MEETING,
            R.drawable.ic_copy_go, R.color.accent_cyan,
            R.string.toggle_copygo_meeting_title, R.string.toggle_copygo_meeting_sub
        )
        addDivider(copyGo)
        addToggleRow(
            inflater, copyGo, IslandPrefs.KEY_COPY_GO_AUTO_DISMISS,
            R.drawable.ic_clock, R.color.accent_clock,
            R.string.toggle_copygo_autodismiss_title, R.string.toggle_copygo_autodismiss_sub
        )

        // Interaction & Motion Section
        val interaction = findViewById<LinearLayout>(R.id.interaction_container)
        addToggleRow(
            inflater, interaction, IslandPrefs.KEY_GESTURES,
            R.drawable.ic_shield, R.color.accent_emerald,
            R.string.toggle_gestures_title, R.string.toggle_gestures_sub
        )
        addDivider(interaction)
        addToggleRow(
            inflater, interaction, IslandPrefs.KEY_SPRING_ANIMATIONS,
            R.drawable.ic_waveform, R.color.accent_violet,
            R.string.toggle_spring_title, R.string.toggle_spring_sub
        )
    }

    private fun addToggleRow(
        inflater: LayoutInflater,
        parent: LinearLayout,
        key: String,
        iconRes: Int,
        tintColorRes: Int,
        titleRes: Int,
        subRes: Int
    ) {
        val row = inflater.inflate(R.layout.item_toggle_row, parent, false)
        val accent = ContextCompat.getColor(this, tintColorRes)
        val iconWrap = row.findViewById<FrameLayout>(R.id.row_icon_wrap)
        val icon = row.findViewById<ImageView>(R.id.row_icon)
        val title = row.findViewById<TextView>(R.id.row_title)
        val subtitle = row.findViewById<TextView>(R.id.row_subtitle)
        val toggle = row.findViewById<Switch>(R.id.row_switch)

        iconWrap.background = GlassDrawableFactory.iconChipBackground(accent)
        icon.setImageResource(iconRes)
        icon.imageTintList = ColorStateList.valueOf(accent)
        title.setText(titleRes)
        subtitle.setText(subRes)

        toggle.setOnCheckedChangeListener { _, checked ->
            if (!suppressSwitchCallbacks) {
                IslandPrefs.setBoolean(key, checked)
            }
        }
        toggleSwitches[key] = toggle
        parent.addView(row)
    }

    private fun addDivider(parent: LinearLayout) {
        val view = View(this)
        val density = resources.displayMetrics.density
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (1f * density).toInt().coerceAtLeast(1)
        ).apply {
            marginStart = (44f * density).toInt()
            marginEnd = (8f * density).toInt()
        }
        view.setBackgroundColor(ContextCompat.getColor(this, R.color.glass_divider))
        parent.addView(view, params)
    }

    private fun syncHeaderAndSwitches(snapshot: IslandPrefsSnapshot) {
        suppressSwitchCallbacks = true
        masterSwitch.isChecked = snapshot.masterEnabled
        toggleSwitches[IslandPrefs.KEY_CLOCK]?.isChecked = snapshot.clockEnabled
        toggleSwitches[IslandPrefs.KEY_RECORDING]?.isChecked = snapshot.recordingEnabled
        toggleSwitches[IslandPrefs.KEY_MEDIA]?.isChecked = snapshot.mediaEnabled
        toggleSwitches[IslandPrefs.KEY_NAV]?.isChecked = snapshot.navEnabled
        toggleSwitches[IslandPrefs.KEY_COPY_GO]?.isChecked = snapshot.copyGoEnabled
        toggleSwitches[IslandPrefs.KEY_COPY_GO_PHONE]?.isChecked = snapshot.copyGoPhone
        toggleSwitches[IslandPrefs.KEY_COPY_GO_URL]?.isChecked = snapshot.copyGoUrl
        toggleSwitches[IslandPrefs.KEY_COPY_GO_MEETING]?.isChecked = snapshot.copyGoMeeting
        toggleSwitches[IslandPrefs.KEY_COPY_GO_AUTO_DISMISS]?.isChecked = snapshot.copyGoAutoDismiss
        toggleSwitches[IslandPrefs.KEY_GENERIC]?.isChecked = snapshot.genericEnabled
        toggleSwitches[IslandPrefs.KEY_GESTURES]?.isChecked = snapshot.gesturesEnabled
        toggleSwitches[IslandPrefs.KEY_SPRING_ANIMATIONS]?.isChecked = snapshot.springAnimationsEnabled
        suppressSwitchCallbacks = false

        headerBadge.setText(if (snapshot.masterEnabled) R.string.status_active else R.string.status_paused)
        headerBadge.setTextColor(
            ContextCompat.getColor(
                this,
                if (snapshot.masterEnabled) R.color.accent_emerald else R.color.accent_clock
            )
        )
    }

    private fun refreshHealth() {
        val report = PermissionHealthChecker.check(this)
        val lmkd = LmkdHealthCheck.inspect(this)
        val inflater = LayoutInflater.from(this)
        healthRowsContainer.removeAllViews()

        addHealthGrantRow(inflater, R.string.health_accessibility, report.accessibility)
        addHealthGrantRow(inflater, R.string.health_notif_listener, report.notifListener)
        addHealthGrantRow(inflater, R.string.health_fg_service, report.foregroundService)
        addHealthGrantRow(inflater, R.string.health_battery, report.batteryWhitelisted)
        addHealthGrantRow(inflater, R.string.health_write_secure, report.writeSecureSettings)
        addHealthGrantRow(inflater, R.string.health_dump, report.dumpPermission)
        if (report.postNotifications != GrantState.NOT_APPLICABLE) {
            addHealthGrantRow(inflater, R.string.health_post_notif, report.postNotifications)
        }

        addHealthMetricRow(
            inflater,
            getString(R.string.health_lmkd_tier),
            lmkd.oomTierLabel,
            if (lmkd.isProtectedTier) R.color.accent_emerald else R.color.accent_clock
        )
        addHealthMetricRow(
            inflater,
            getString(R.string.health_pss_label),
            LmkdHealthCheck.formatPss(lmkd.totalPssMb),
            if (lmkd.withinBudget) R.color.accent_emerald else R.color.accent_record_crimson
        )
    }

    private fun addHealthGrantRow(inflater: LayoutInflater, labelRes: Int, state: GrantState) {
        val (valueRes, colorRes) = when (state) {
            GrantState.GRANTED -> R.string.status_granted to R.color.accent_emerald
            GrantState.OEM_BLOCKED -> R.string.status_oem_blocked to R.color.accent_clock
            GrantState.MISSING -> R.string.status_missing to R.color.accent_record_crimson
            GrantState.NOT_APPLICABLE -> R.string.status_na to R.color.text_muted
        }
        addHealthMetricRow(inflater, getString(labelRes), getString(valueRes), colorRes)
    }

    private fun addHealthMetricRow(
        inflater: LayoutInflater,
        label: String,
        value: String,
        colorRes: Int
    ) {
        val row = inflater.inflate(R.layout.item_health_row, healthRowsContainer, false)
        val accent = ContextCompat.getColor(this, colorRes)
        val dot = row.findViewById<View>(R.id.health_dot)
        val dotBg = (dot.background as? GradientDrawable)?.mutate() as? GradientDrawable
        if (dotBg != null) {
            dotBg.setColor(accent)
            dot.background = dotBg
        }
        row.findViewById<TextView>(R.id.health_label).text = label
        val valView = row.findViewById<TextView>(R.id.health_value)
        valView.text = value
        valView.setTextColor(accent)
        healthRowsContainer.addView(row)
    }

    /**
     * Android 10+ allows clipboard reads while app is in foreground focus;
     * offers Copy & Go immediately without any background polling or IME tricks.
     */
    private fun checkForegroundClipboardForCopyGo() {
        val prefs = IslandPrefs.current
        if (!prefs.masterEnabled || !prefs.copyGoEnabled) return
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        val clip = runCatching { cm.primaryClip }.getOrNull() ?: return
        if (clip.itemCount <= 0) return
        val text = clip.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        if (text.isBlank()) return
        val payload = PayloadParser.parseCopyGoText(
            key = "clip_${text.hashCode()}",
            sourcePackage = packageName,
            rawText = text,
            prefs = prefs
        ) ?: return
        inlinePreviewController.bind(payload)
        if (IslandStateBus.accessibilityConnected) {
            IslandStateBus.post(payload)
        }
    }

    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }
    }
}
