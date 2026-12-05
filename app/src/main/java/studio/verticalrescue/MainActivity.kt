package studio.verticalrescue

import android.annotation.SuppressLint
import android.app.Activity
import android.app.WallpaperManager
import android.content.*
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.view.*
import android.view.animation.PathInterpolator
import android.widget.*
import kotlin.math.roundToInt

/**
 * Interactive Pixel 10 Pro Design Studio, Live Battery & Choreography Sandbox, and One-Tap Setup Launcher.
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
    private var level = 76
    private var charging = true
    private var showGuides = false
    private var surface = Surface.LOCK
    private var tapCycle = 0

    // Responsive cubic-bezier(0.23, 1, 0.32, 1) ease-out curve for crisp tactile press animations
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
        letterSpace: Float = 0f
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        letterSpacing = letterSpace
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun space(n: Int) = Space(this).apply { minimumHeight = dp(n); minimumWidth = dp(n) }

    /** Attaches subtle 0.965x tactile press-scale & haptic tick to interactive controls. */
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

    private fun button(value: String, style: Int = 0, action: (Button) -> Unit) = Button(this).apply {
        // style: 0 = elevated card button, 1 = primary crimson-violet CTA, 2 = active pill, 3 = ghost tab
        text = value
        isAllCaps = false
        textSize = 13.2f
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
        val battery = PowerSource(this).snapshot()
        level = saved?.getInt("level") ?: battery.level
        charging = saved?.getBoolean("charging") ?: battery.charging
        showGuides = saved?.getBoolean("guides") ?: false
        surface = Surface.entries[(saved?.getInt("surface") ?: 0).coerceIn(0, Surface.entries.lastIndex)]
        layout()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        layout()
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
        preview.showClock = surface == Surface.AOD || surface == Surface.SAVER
        preview.showSafeZoneGuides = showGuides && surface == Surface.LOCK
        val st = currentSimState()
        statusBadge?.text = st.status
        statusBadge?.setTextColor(if (charging) cyan else if (level <= 15) crimson else muted)
        preview.contentDescription = "Pixel 10 Pro rescue preview, ${surface.label}, $level percent, ${st.status}"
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
            dp(38), dp(38)
        )
        head.addView(space(10))
        val titles = column()
        titles.addView(label("Vertical Rescue", 20f, ink, medium = true))
        titles.addView(space(2))
        titles.addView(label("4K 3D Relief · Pixel 10 Pro Edition", 11f, muted, medium = true, letterSpace = 0.03f))
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))

        // Quick Pixel Safe-Zone Guide pill (helpful when framing Lock Screen!)
        val guideBtn = button(if (showGuides) "Guides: ON" else "Safe Zones", if (showGuides) 2 else 0) {
            showGuides = !showGuides
            if (showGuides && surface != Surface.LOCK) surface = Surface.LOCK
            layout()
        }.apply {
            textSize = 11.5f
            setPadding(dp(10), 0, dp(10), 0)
        }
        head.addView(guideBtn, -2, dp(32))
        sceneColumn.addView(head, -1, dp(48))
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
                    }
                    play(seq)
                }
            }
        }
        frame.addView(preview)

        // Floating glassmorphic 4-surface switcher
        val tabs = row().apply {
            background = bg(if (dark) 0xd80b0d17.toInt() else 0xe6ffffff.toInt(), 15, edge)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        for (s in Surface.entries) {
            equal(tabs, button(s.label, if (s == surface) 2 else 3) {
                surface = s
                layout()
            }.apply {
                textSize = 11.8f
                contentDescription = "Preview ${s.label} surface"
            }, 32)
        }
        frame.addView(tabs, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(10), dp(10), dp(10), 0)
        })

        // Subtle interactive hint pill at bottom-right of preview
        val tapHint = label("Tap stage to play", 10.2f, if (dark) 0xaa94a3b8.toInt() else 0xaa475569.toInt(), medium = true).apply {
            background = bg(if (dark) 0x880b0d17.toInt() else 0x99ffffff.toInt(), 10)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        frame.addView(tapHint, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(0, 0, dp(10), dp(10))
        })

        sceneColumn.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        // === BOTTOM / RIGHT COLUMN: STUDIO CONTROLS & ONE-TAP SETUP ===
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
            val maxH = if (available < 760) dp((available * 0.44f).toInt()) else dp(370)
            root.addView(scroll, LinearLayout.LayoutParams(-1, maxH))
        }
        controls.addView(space(10))

        // 1. Primary Pixel 10 Pro Activation CTAs right at thumb reach!
        val setup = row()
        controls.addView(setup)
        equal(setup, button("Set Live Wallpaper", 1) {
            launch(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                    ComponentName(this, SpideyWallpaperService::class.java)
                ),
                Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)
            )
        }, 48)
        gapH(setup)
        equal(setup, button("Charging AOD / Saver", 0) {
            launch(Intent(SystemSettings.ACTION_DREAM_SETTINGS), Intent(SystemSettings.ACTION_DISPLAY_SETTINGS))
        }, 48)
        controls.addView(space(8))

        // 2. Three Live Choreography Triggers
        val choreo = row()
        controls.addView(choreo)
        fun playInColor(kind: Rescue) {
            if (surface == Surface.AOD) {
                surface = Surface.LOCK
                layout()
            }
            preview.play(kind)
        }
        equal(choreo, button("▶ Dive Catch") { playInColor(Rescue.CATCH) }.apply { textSize = 12.2f }, 40)
        gapH(choreo, 6)
        equal(choreo, button("▶ Web Shot") { playInColor(Rescue.WEB) }.apply { textSize = 12.2f }, 40)
        gapH(choreo, 6)
        equal(choreo, button("⚡ Charge Surge") {
            charging = true
            playInColor(Rescue.SURGE)
            applySurface()
        }.apply { textSize = 12.2f }, 40)
        controls.addView(space(10))

        // 3. Battery Physics & Power Simulator Card
        val sim = card()
        controls.addView(sim)
        val batteryRow = row()
        batteryRow.addView(label("Simulated Battery", 13.5f, ink, medium = true), LinearLayout.LayoutParams(0, -2, 1f))
        statusBadge = label(currentSimState().status, 10.5f, cyan, medium = true, letterSpace = 0.08f)
        batteryRow.addView(statusBadge)
        batteryRow.addView(space(8))
        val valueLabel = label("$level%", 14f, crimson, medium = true)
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
        equal(choices, button(if (charging) "⚡ Charging" else "Unplugged") { btn ->
            charging = !charging
            btn.text = if (charging) "⚡ Charging" else "Unplugged"
            if (charging && surface != Surface.AOD) preview.play(Rescue.SURGE)
            applySurface()
        }.apply { textSize = 12.5f }, 40)
        gapH(choices, 6)

        val themeName = when (Settings.theme(this)) {
            Settings.THEME_DARK -> "Dark"
            Settings.THEME_LIGHT -> "Pearl"
            else -> "System"
        }
        equal(choices, button("Theme: $themeName") {
            Settings.setTheme(this, (Settings.theme(this) + 1) % 3)
            layout()
        }.apply { textSize = 12.5f }, 40)
        gapH(choices, 6)

        equal(choices, button("Sync Live") {
            val real = PowerSource(this).snapshot()
            level = real.level
            charging = real.charging
            layout()
        }.apply { textSize = 12.5f }, 40)
        controls.addView(space(10))

        // 4. Pixel 10 Pro Surface & Charging AOD Preferences Card
        val prefs = card()
        controls.addView(prefs)
        prefs.addView(label("When Charging (Screen Saver / AOD Mode)", 13.2f, ink, medium = true))
        prefs.addView(space(3))
        prefs.addView(label("Enable in Pixel Settings → Display → Screen saver → While charging", 11.2f, muted))
        prefs.addView(space(8))

        val saverModes = row()
        val curSaver = Settings.saverMode(this)
        val saverLabels = arrayOf("Hybrid → AOD", "AOD Always", "Full Neon")
        for (i in saverLabels.indices) {
            if (i > 0) gapH(saverModes, 6)
            equal(saverModes, button(saverLabels[i], if (curSaver == i) 2 else 0) {
                Settings.setSaverMode(this, i)
                surface = if (i == Settings.SAVER_AOD) Surface.AOD else Surface.SAVER
                layout()
            }.apply { textSize = 11.8f }, 36)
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
                "Tip: In Pixel Wallpaper Picker choose “Home & lock screens” (or “Lock screen”) — then enable Vertical Rescue in Screen Saver (“While charging”) for automatic Charging AOD.",
                11f, muted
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
    }

    override fun onPause() {
        if (::preview.isInitialized) preview.active = false
        super.onPause()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("level", level)
        out.putBoolean("charging", charging)
        out.putBoolean("guides", showGuides)
        out.putInt("surface", surface.ordinal)
    }
}
