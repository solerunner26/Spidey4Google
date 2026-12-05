package studio.verticalrescue

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.WallpaperManager
import android.content.*
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.view.animation.PathInterpolator
import android.widget.*
import kotlin.math.roundToInt

/**
 * Interactive Pixel 10 Pro Design Studio, Live Battery & Choreography Sandbox, One-Tap Setup Launcher,
 * and Built-in GitHub Release OTA Self-Updater.
 */
class MainActivity : Activity() {
    private enum class Surface(val label: String) {
        LOCK("Lock"),
        AOD("Charge AOD"),
        SAVER("Saver"),
        HOME("Home")
    }

    private lateinit var preview: RescueView
    private var statusBadge: TextView? = null
    private var updateSlot: LinearLayout? = null
    private var updateHeaderBtn: Button? = null
    private var promptedReleaseTag: String? = null
    private var activeDialog: AlertDialog? = null

    private var level = 76
    private var charging = true
    private var showGuides = false
    private var surface = Surface.LOCK
    private var tapCycle = 0

    private val easeOut = PathInterpolator(0.23f, 1f, 0.32f, 1f)

    private val dark get() = Settings.isDark(this)
    private val page get() = if (dark) 0xff06070d.toInt() else 0xfff2f5fa.toInt()
    private val panel get() = if (dark) 0xff10121c.toInt() else 0xffffffff.toInt()
    private val panelElevated get() = if (dark) 0xff181b28.toInt() else 0xfff8fafc.toInt()
    private val edge get() = if (dark) 0xff262a3b.toInt() else 0xffdbe2ee.toInt()
    private val ink get() = if (dark) 0xfff4f6fc.toInt() else 0xff0f172a.toInt()
    private val muted get() = if (dark) 0xff949db5.toInt() else 0xff556278.toInt()
    private val crimson get() = if (dark) 0xffff3864.toInt() else 0xffdc143c.toInt()
    private val cyan get() = if (dark) 0xff38bdf8.toInt() else 0xff0284c7.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private fun dpF(v: Float) = v * resources.displayMetrics.density

    private fun bg(color: Int, radiusDp: Int, strokeColor: Int? = null, strokeWidthDp: Float = 1f) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null) setStroke(maxOf(1, dpF(strokeWidthDp).roundToInt()), strokeColor)
        }

    private fun gradientBg(colors: IntArray, radiusDp: Int, strokeColor: Int? = null) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(1), strokeColor)
        }

    private fun label(
        value: String,
        size: Float,
        color: Int = ink,
        medium: Boolean = false,
        letterSpace: Float = 0f,
        singleLine: Boolean = false
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        letterSpacing = letterSpace
        if (singleLine) {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun space(n: Int) = Space(this).apply { minimumHeight = dp(n); minimumWidth = dp(n) }

    @SuppressLint("ClickableViewAccessibility")
    private fun View.withPressFeedback() = apply {
        setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.965f).scaleY(0.965f).setDuration(110L).setInterpolator(easeOut).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160L).setInterpolator(easeOut).start()
            }
            false
        }
    }

    private fun haptic(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    private fun button(value: String, style: Int = 0, maxSp: Int = 13, action: (Button) -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        textSize = maxSp.toFloat()
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setAutoSizeTextTypeUniformWithConfiguration(8, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
        setPadding(dp(8), 0, dp(8), 0)
        stateListAnimator = null
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(
            when (style) {
                1 -> Color.WHITE
                2 -> if (dark) 0xff090b12.toInt() else Color.WHITE
                3 -> muted
                else -> ink
            }
        )
        background = when (style) {
            1 -> gradientBg(intArrayOf(0xffff2452.toInt(), 0xffc026d3.toInt()), 16)
            2 -> bg(if (dark) 0xfff1f5f9.toInt() else 0xff0f172a.toInt(), 12)
            3 -> null
            else -> bg(panelElevated, 14, edge)
        }
        withPressFeedback()
        setOnClickListener {
            haptic(this)
            action(this)
        }
    }

    private fun equal(group: LinearLayout, v: View, hDp: Int) {
        group.addView(v, LinearLayout.LayoutParams(0, dp(hDp), 1f))
    }

    private fun gapH(group: LinearLayout, wDp: Int = 8) = group.addView(space(wDp))

    private fun card() = column().apply {
        background = bg(panel, 20, edge)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        AppUpdater.cleanupOldFiles(this)
        val battery = PowerSource(this).snapshot()
        level = saved?.getInt("level") ?: battery.level
        charging = saved?.getBoolean("charging") ?: battery.charging
        showGuides = saved?.getBoolean("guides") ?: false
        promptedReleaseTag = saved?.getString("prompted_tag")
        surface = Surface.entries[(saved?.getInt("surface") ?: 0).coerceIn(0, Surface.entries.lastIndex)]
        layout()
        AppUpdater.checkForUpdates(this, manual = false)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        layout()
        renderUpdateStatus(AppUpdater.status)
    }

    private fun launch(intent: Intent, fallback: Intent? = null) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            if (fallback != null) launch(fallback)
            else Toast.makeText(this, "This settings panel is unavailable on your device.", Toast.LENGTH_LONG).show()
        }
    }

    private fun currentSimState() = RescueState(level, charging, dark, if (charging) "FAST CHARGE" else "")

    private fun applySurface() {
        val saverMode = Settings.saverMode(this)
        preview.hud = when (surface) {
            Surface.HOME -> Hud.NONE
            Surface.LOCK -> if (Settings.lockHud(this)) Hud.LOCK else Hud.NONE
            Surface.AOD -> Hud.LOCK
            Surface.SAVER -> Hud.FULL
        }
        preview.aodTarget = when (surface) {
            Surface.AOD -> 1f
            Surface.SAVER -> if (saverMode == Settings.SAVER_AOD) 1f else 0f
            else -> 0f
        }
        preview.showClock = (surface == Surface.AOD || surface == Surface.SAVER) && Settings.aodClock(this)
        preview.showSafeZoneGuides = showGuides && surface == Surface.LOCK
        val st = currentSimState()
        statusBadge?.text = st.status
        statusBadge?.setTextColor(if (charging) cyan else if (level <= 15) crimson else muted)
        preview.contentDescription = "Pixel 10 Pro rescue preview, ${surface.label}, $level percent, ${st.status}"
    }

    /** Shows an automatic prompt dialog once per discovered new GitHub final release. */
    private fun maybeShowUpdateDialog(release: AppUpdater.ReleaseInfo, currentVer: String) {
        if (isFinishing || isDestroyed || promptedReleaseTag == release.tagName) return
        promptedReleaseTag = release.tagName
        activeDialog?.dismiss()

        val sizeMb = "%.1f MB".format(release.apkSizeBytes / 1_048_576f)
        val summary = buildString {
            append("Version ${release.version} is ready to install (currently v$currentVer · $sizeMb).\n\n")
            if (release.notes.isNotEmpty()) {
                val trimmed = if (release.notes.length > 700) release.notes.take(700) + "…" else release.notes
                append(trimmed)
            } else {
                append("Includes the latest Pixel 10 Pro optimizations, artwork, and stability improvements.")
            }
        }

        activeDialog = AlertDialog.Builder(this, if (dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle("Update Available · v${release.version}")
            .setMessage(summary)
            .setPositiveButton("Update & Install") { _, _ ->
                AppUpdater.downloadAndInstall(this, release)
            }
            .setNegativeButton("Later", null)
            .create().also { it.show() }
    }

    /** Renders live OTA updater state into the Studio Update Banner card. */
    private fun renderUpdateStatus(st: AppUpdater.Status) {
        val ver = AppUpdater.installedVersionName(this)
        updateHeaderBtn?.text = when (st) {
            is AppUpdater.Status.Checking -> "Checking…"
            is AppUpdater.Status.Available -> "⬆ v${st.release.version}"
            is AppUpdater.Status.Downloading -> "⬇ ${st.percent}%"
            else -> "v$ver · Update"
        }

        val slot = updateSlot ?: return
        slot.removeAllViews()

        when (st) {
            is AppUpdater.Status.Idle -> {
                slot.visibility = View.GONE
            }
            is AppUpdater.Status.Checking -> {
                slot.visibility = View.VISIBLE
                val c = card()
                c.addView(label("Checking GitHub for a newer final release…", 12.5f, cyan, medium = true))
                slot.addView(c)
                slot.addView(space(8))
            }
            is AppUpdater.Status.UpToDate -> {
                slot.visibility = View.VISIBLE
                val c = card()
                val r = row()
                r.addView(label("✓ You're on the latest final version (v${st.currentVersion})", 12.5f, cyan, medium = true, singleLine = true), LinearLayout.LayoutParams(0, -2, 1f))
                c.addView(r)
                slot.addView(c)
                slot.addView(space(8))
            }
            is AppUpdater.Status.Available -> {
                slot.visibility = View.VISIBLE
                val c = column().apply {
                    background = bg(panelElevated, 18, cyan, 1.3f)
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                }
                val topRow = row()
                val infoCol = column()
                infoCol.addView(label("New Final Version v${st.release.version} Available", 13.5f, ink, medium = true, singleLine = true))
                infoCol.addView(space(2))
                infoCol.addView(label("Installed: v${st.currentVersion} · Download: ${"%.1f".format(st.release.apkSizeBytes / 1_048_576f)} MB", 11.2f, muted, singleLine = true))
                topRow.addView(infoCol, LinearLayout.LayoutParams(0, -2, 1f))
                topRow.addView(space(8))
                topRow.addView(button("Install Now", 1, 12) {
                    AppUpdater.downloadAndInstall(this, st.release)
                }, dp(108), dp(38))
                c.addView(topRow)
                slot.addView(c)
                slot.addView(space(8))
                maybeShowUpdateDialog(st.release, st.currentVersion)
            }
            is AppUpdater.Status.Downloading -> {
                slot.visibility = View.VISIBLE
                val c = card()
                c.addView(label("Downloading Vertical Rescue v${st.release.version}… ${st.percent}% (${"%.1f".format(st.downloadedMb)} / ${"%.1f".format(st.totalMb)} MB)", 12.2f, ink, medium = true, singleLine = true))
                c.addView(space(6))
                c.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = st.percent
                    progressTintList = ColorStateList.valueOf(cyan)
                    progressBackgroundTintList = ColorStateList.valueOf(edge)
                }, -1, dp(10))
                slot.addView(c)
                slot.addView(space(8))
            }
            is AppUpdater.Status.NeedsPermission -> {
                slot.visibility = View.VISIBLE
                val c = column().apply {
                    background = bg(panelElevated, 18, crimson, 1.3f)
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                }
                c.addView(label("Allow Vertical Rescue to install in-app updates", 13f, ink, medium = true))
                c.addView(space(3))
                c.addView(label("Tap below to enable “Install unknown apps” once — installation will resume automatically.", 11.2f, muted))
                c.addView(space(8))
                c.addView(button("Grant Update Permission", 1, 12) {
                    AppUpdater.openInstallPermissionSettings(this)
                }, -1, dp(40))
                slot.addView(c)
                slot.addView(space(8))
            }
            is AppUpdater.Status.NeedsCleanReinstall -> {
                slot.visibility = View.VISIBLE
                val c = column().apply {
                    background = bg(panelElevated, 18, crimson, 1.3f)
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                }
                c.addView(label("Clean Reinstall Required for v${st.release.version}", 13.2f, ink, medium = true))
                c.addView(space(4))
                c.addView(label("${st.reason} We safely saved ${st.savedPublicName} into your phone's Downloads folder first so nothing is lost. Tap below to remove the old build, then tap ${st.savedPublicName} in Files → Downloads.", 11.2f, muted))
                c.addView(space(8))
                c.addView(button("Remove Conflicting Old Build", 1, 12) {
                    AppUpdater.promptOldAppUninstall(this)
                }, -1, dp(40))
                slot.addView(c)
                slot.addView(space(8))
            }
            is AppUpdater.Status.Installing -> {
                slot.visibility = View.VISIBLE
                val c = card()
                c.addView(label("Launching Android Package Installer for v${st.release.version}…", 12.5f, cyan, medium = true))
                slot.addView(c)
                slot.addView(space(8))
            }
            is AppUpdater.Status.ReadyToInstall -> {
                slot.visibility = View.VISIBLE
                val c = card()
                c.addView(button("Install Downloaded v${st.release.version}", 1, 12) {
                    AppUpdater.downloadAndInstall(this, st.release)
                }, -1, dp(40))
                slot.addView(c)
                slot.addView(space(8))
            }
            is AppUpdater.Status.Error -> {
                slot.visibility = View.VISIBLE
                val c = card()
                c.addView(label(st.message, 12f, crimson, medium = true))
                if (st.retryRelease != null) {
                    c.addView(space(8))
                    c.addView(button("Retry Update", 0, 12) {
                        AppUpdater.downloadAndInstall(this, st.retryRelease)
                    }, -1, dp(38))
                }
                slot.addView(c)
                slot.addView(space(8))
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun layout() {
        if (::preview.isInitialized) {
            preview.active = false
            (preview.parent as? ViewGroup)?.removeView(preview)
        }
        val wide = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
        val root = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(page)
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left + dp(14), bars.top + dp(6), bars.right + dp(14), bars.bottom + dp(8))
            insets
        }

        // === TOP / LEFT COLUMN: LIVE PIXEL 10 PRO STAGE ===
        val sceneColumn = column()
        root.addView(sceneColumn, if (wide) LinearLayout.LayoutParams(0, -1, 1.05f) else LinearLayout.LayoutParams(-1, 0, 1f))

        val head = row()
        head.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_rescue)
                background = bg(0xff0b0d18.toInt(), 11, edge)
                clipToOutline = true
            },
            dp(36), dp(36)
        )
        head.addView(space(8))
        val titles = column()
        titles.addView(label("Vertical Rescue", 18.5f, ink, medium = true, singleLine = true))
        titles.addView(space(2))
        titles.addView(label("Pixel 10 Pro · 4K 3D Edition", 10.8f, muted, medium = true, singleLine = true))
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(space(6))

        val guideBtn = button(if (showGuides) "Guides ON" else "Safe Zones", if (showGuides) 2 else 0, 11) {
            showGuides = !showGuides
            if (showGuides && surface != Surface.LOCK) surface = Surface.LOCK
            layout()
            renderUpdateStatus(AppUpdater.status)
        }.apply { setPadding(dp(8), 0, dp(8), 0) }
        head.addView(guideBtn, dp(76), dp(32))
        head.addView(space(6))

        val verStr = AppUpdater.installedVersionName(this)
        updateHeaderBtn = button("v$verStr · Update", 0, 11) {
            promptedReleaseTag = null
            AppUpdater.checkForUpdates(this, manual = true)
        }.apply {
            setPadding(dp(8), 0, dp(8), 0)
            contentDescription = "Installed version $verStr. Tap to check GitHub for updates."
        }
        head.addView(updateHeaderBtn, dp(88), dp(32))

        sceneColumn.addView(head, -1, dp(46))
        sceneColumn.addView(space(6))

        val frame = FrameLayout(this).apply {
            background = bg(if (dark) 0xff020308.toInt() else 0xfff8fafc.toInt(), 24)
            clipToOutline = true
            foreground = bg(Color.TRANSPARENT, 24, edge)
        }
        if (!::preview.isInitialized) {
            preview = RescueView(this) { currentSimState() }.apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                setOnClickListener {
                    haptic(this)
                    val seq = arrayOf(Rescue.CATCH, Rescue.WEB, Rescue.SURGE)[tapCycle++ % 3]
                    if (surface == Surface.AOD) {
                        surface = Surface.LOCK
                        layout()
                        renderUpdateStatus(AppUpdater.status)
                    }
                    play(seq)
                }
            }
        }
        frame.addView(preview)

        val tabs = row().apply {
            background = bg(if (dark) 0xd80b0d17.toInt() else 0xe6ffffff.toInt(), 15, edge)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        for (s in Surface.entries) {
            equal(tabs, button(s.label, if (s == surface) 2 else 3, 12) {
                surface = s
                layout()
                renderUpdateStatus(AppUpdater.status)
            }.apply {
                contentDescription = "Preview ${s.label} surface"
            }, 32)
        }
        frame.addView(tabs, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(10), dp(10), dp(10), 0)
        })

        val tapHint = label("Tap stage to play", 10f, if (dark) 0xaa94a3b8.toInt() else 0xaa475569.toInt(), medium = true, singleLine = true).apply {
            background = bg(if (dark) 0x880b0d17.toInt() else 0x99ffffff.toInt(), 10)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        frame.addView(tapHint, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(10), dp(10))
        })

        sceneColumn.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        // === BOTTOM / RIGHT COLUMN: OTA UPDATER + STUDIO CONTROLS ===
        val controls = column()
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(controls)
        }
        if (wide) {
            root.addView(space(14))
            root.addView(scroll, LinearLayout.LayoutParams(0, -1, 0.95f))
        } else {
            val available = resources.configuration.screenHeightDp
            val maxH = if (available < 760) dp((available * 0.44f).toInt()) else dp(376)
            root.addView(scroll, LinearLayout.LayoutParams(-1, maxH))
        }
        controls.addView(space(10))

        // Dynamic Self-Updater Slot (hidden when idle, auto-expands when update available/downloading)
        updateSlot = column().apply { visibility = View.GONE }
        controls.addView(updateSlot)

        // 1. Primary Pixel 10 Pro Activation CTAs
        val setup = row()
        controls.addView(setup)
        equal(setup, button("Set Live Wallpaper", 1, 13) {
            launch(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this, SpideyWallpaperService::class.java)
                ),
                Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
            )
        }, 48)
        gapH(setup)
        equal(setup, button("Charging AOD / Saver", 0, 13) {
            launch(Intent(SystemSettings.ACTION_DREAM_SETTINGS), Intent(SystemSettings.ACTION_DISPLAY_SETTINGS))
        }, 48)
        controls.addView(space(8))

        // 2. Three Choreography Triggers
        val choreo = row()
        controls.addView(choreo)
        fun playInColor(kind: Rescue) {
            if (surface == Surface.AOD) {
                surface = Surface.LOCK
                layout()
                renderUpdateStatus(AppUpdater.status)
            }
            preview.play(kind)
        }
        equal(choreo, button("▶ Dive Catch", 0, 12) { playInColor(Rescue.CATCH) }, 40)
        gapH(choreo, 6)
        equal(choreo, button("▶ Web Shot", 0, 12) { playInColor(Rescue.WEB) }, 40)
        gapH(choreo, 6)
        equal(choreo, button("⚡ Charge Surge", 0, 12) {
            charging = true
            playInColor(Rescue.SURGE)
            applySurface()
        }, 40)
        controls.addView(space(10))

        // 3. Battery Physics & Power Simulator Card
        val sim = card()
        controls.addView(sim)
        val batteryRow = row()
        batteryRow.addView(label("Simulated Battery", 13.2f, ink, medium = true, singleLine = true), LinearLayout.LayoutParams(0, -2, 1f))
        statusBadge = label(currentSimState().status, 10.2f, cyan, medium = true, letterSpace = 0.06f, singleLine = true)
        batteryRow.addView(statusBadge)
        batteryRow.addView(space(8))
        val valueLabel = label("$level%", 13.8f, crimson, medium = true, singleLine = true)
        batteryRow.addView(valueLabel)
        sim.addView(batteryRow)

        val seekBar = SeekBar(this).apply {
            max = 100
            progress = level
            contentDescription = "Simulated battery percentage"
            progressTintList = ColorStateList.valueOf(crimson)
            thumbTintList = ColorStateList.valueOf(crimson)
            progressBackgroundTintList = ColorStateList.valueOf(edge)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    level = p
                    valueLabel.text = "$p%"
                    applySurface()
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }
        sim.addView(seekBar, -1, dp(38))

        val choices = row()
        sim.addView(choices)
        equal(choices, button(if (charging) "⚡ Charging" else "Unplugged", 0, 12) { btn ->
            charging = !charging
            btn.text = if (charging) "⚡ Charging" else "Unplugged"
            if (charging && surface != Surface.AOD) preview.play(Rescue.SURGE)
            applySurface()
        }, 40)
        gapH(choices, 6)

        val themeName = when (Settings.theme(this)) {
            Settings.THEME_DARK -> "Dark"
            Settings.THEME_LIGHT -> "Pearl"
            else -> "System"
        }
        equal(choices, button("Theme: $themeName", 0, 12) {
            Settings.setTheme(this, (Settings.theme(this) + 1) % 3)
            layout()
            renderUpdateStatus(AppUpdater.status)
        }, 40)
        gapH(choices, 6)

        equal(choices, button("Sync Live", 0, 12) {
            val real = PowerSource(this).snapshot()
            level = real.level
            charging = real.charging
            layout()
            renderUpdateStatus(AppUpdater.status)
        }, 40)
        controls.addView(space(10))

        // 4. Pixel 10 Pro Surface & Charging AOD Preferences Card
        val prefs = card()
        controls.addView(prefs)
        val aodHeadRow = row()
        aodHeadRow.addView(label("Charging AOD / Screen Saver Mode", 13.2f, ink, medium = true), LinearLayout.LayoutParams(0, -2, 1f))
        aodHeadRow.addView(button("Launch AOD", 0, 11) {
            startActivity(Intent(this, ChargingAodActivity::class.java))
        }, dp(96), dp(30))
        prefs.addView(aodHeadRow)
        prefs.addView(space(3))
        prefs.addView(label("In Pixel Screen Saver settings: pick Vertical Rescue → While charging, and turn OFF “Low-light clock” so Pixel never replaces Spidey with a digital clock.", 11f, muted))
        prefs.addView(space(8))

        val saverModes = row()
        val curSaver = Settings.saverMode(this)
        val saverLabels = arrayOf("Hybrid → AOD", "AOD Always", "Full Neon")
        for (i in saverLabels.indices) {
            if (i > 0) gapH(saverModes, 6)
            equal(saverModes, button(saverLabels[i], if (curSaver == i) 2 else 0, 11) {
                Settings.setSaverMode(this, i)
                surface = if (i == Settings.SAVER_AOD) Surface.AOD else Surface.SAVER
                layout()
                renderUpdateStatus(AppUpdater.status)
            }, 36)
        }
        prefs.addView(saverModes)
        prefs.addView(space(12))

        fun addToggle(title: String, subtitle: String, get: () -> Boolean, set: (Boolean) -> Unit) {
            val r = row()
            val texts = column()
            texts.addView(label(title, 13.2f, ink, medium = true))
            texts.addView(space(2))
            texts.addView(label(subtitle, 11.2f, muted))
            r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(Switch(this).apply {
                isChecked = get()
                contentDescription = title
                thumbTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(crimson, if (dark) 0xff949db5.toInt() else Color.WHITE)
                )
                trackTintList = ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(crimson and 0x66ffffff, edge)
                )
                setOnCheckedChangeListener { v, checked ->
                    haptic(v)
                    set(checked)
                    applySurface()
                }
            })
            prefs.addView(r, -1, -2)
        }

        val lockServiceActive = SpideyLockAccessibilityService.isEnabled(this)
        addToggle(
            "Double-Tap Home to Lock Screen",
            if (lockServiceActive) "Active · Double-tap empty Home wallpaper to lock (keeps Fingerprint & Face Unlock)"
            else "Needs one-time Accessibility toggle · Tap to enable “Vertical Rescue · Double-Tap Lock”",
            { Settings.doubleTapLock(this) && lockServiceActive },
            { checked ->
                Settings.setDoubleTapLock(this, checked)
                if (checked && !SpideyLockAccessibilityService.isEnabled(this)) {
                    launch(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }
        )
        prefs.addView(space(10))
        addToggle(
            "Show Digital Clock on AOD / Saver",
            "Off by default so pure Spidey & MJ artwork fills your Charging AOD",
            { Settings.aodClock(this) },
            { Settings.setAodClock(this, it) }
        )
        prefs.addView(space(10))
        addToggle(
            "Lock Screen Battery Capsule",
            "Positioned safely below Pixel 10 Pro's ultrasonic fingerprint sensor",
            { Settings.lockHud(this) },
            { Settings.setLockHud(this, it) }
        )
        prefs.addView(space(10))
        addToggle(
            "3D Tilt Parallax & Suit Specular",
            "Subtle multi-plane depth & 3D relief lighting as you tilt the phone",
            { Settings.tiltParallax(this) },
            { Settings.setTiltParallax(this, it) }
        )

        controls.addView(space(8))
        controls.addView(
            label(
                "Installed: v$verStr · Updates are checked automatically from GitHub Final Releases and installed right inside Vertical Rescue.",
                10.8f, muted
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(6), 0, dp(6), dp(6))
            },
            -1, -2
        )

        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(
            if (dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        )
        root.requestApplyInsets()
        applySurface()
        preview.active = true
    }

    override fun onResume() {
        super.onResume()
        if (::preview.isInitialized) preview.active = true
        AppUpdater.attachListener { renderUpdateStatus(it) }
        AppUpdater.resumePendingIfPermitted(this)
    }

    override fun onPause() {
        AppUpdater.attachListener(null)
        if (::preview.isInitialized) preview.active = false
        super.onPause()
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        super.onDestroy()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("level", level)
        out.putBoolean("charging", charging)
        out.putBoolean("guides", showGuides)
        out.putInt("surface", surface.ordinal)
        out.putString("prompted_tag", promptedReleaseTag)
    }
}
