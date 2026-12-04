package studio.verticalrescue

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
import android.widget.*
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private enum class Surface(val label: String) { HOME("Home"), LOCK("Lock"), AOD("Always-on"), SAVER("Saver") }

    private lateinit var preview: RescueView
    private var level = 72
    private var charging = true
    private var surface = Surface.HOME
    private val dark get() = Settings.isDark(this)
    private val ink get() = if (dark) 0xfff0f1fa.toInt() else 0xff111827.toInt()
    private val muted get() = if (dark) 0xff9aa1b5.toInt() else 0xff5b6478.toInt()
    private val panel get() = if (dark) 0xff12131b.toInt() else 0xffffffff.toInt()
    private val edge get() = if (dark) 0xff2a2c38.toInt() else 0xffdde2ea.toInt()
    private val accent get() = if (dark) 0xffff4d6d.toInt() else 0xffd1173b.toInt()
    private val page get() = if (dark) 0xff07080d.toInt() else 0xfff3f5f9.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private fun bg(color: Int, r: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(r).toFloat(); if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun label(value: String, size: Float, color: Int = ink, medium: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color); includeFontPadding = false
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        gravity = Gravity.CENTER_VERTICAL
    }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun space(n: Int) = Space(this).apply { minimumHeight = dp(n); minimumWidth = dp(n) }
    private fun button(value: String, style: Int = 0, action: () -> Unit) = Button(this).apply {
        // style: 0 = outlined, 1 = primary, 2 = selected chip
        text = value; isAllCaps = false; textSize = 14f; setPadding(dp(6), 0, dp(6), 0)
        stateListAnimator = null; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(if (style == 1) Color.WHITE else if (style == 2) (if (dark) 0xff0b0d18.toInt() else Color.WHITE) else ink)
        background = when (style) {
            1 -> bg(accent, 16)
            2 -> bg(if (dark) 0xffe8ecf5.toInt() else 0xff1f2937.toInt(), 12)
            else -> bg(panel, 14, edge)
        }
        setOnClickListener { action() }
    }
    private fun equal(group: LinearLayout, v: View, h: Int) { group.addView(v, LinearLayout.LayoutParams(0, dp(h), 1f)) }
    private fun gapH(group: LinearLayout) = group.addView(space(8))
    private fun card() = column().apply { background = bg(panel, 20, edge); setPadding(dp(14), dp(12), dp(14), dp(12)) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val battery = PowerSource(this).snapshot()
        level = saved?.getInt("level") ?: battery.level
        charging = saved?.getBoolean("charging") ?: battery.charging
        surface = Surface.entries[saved?.getInt("surface") ?: 0]
        layout()
    }

    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig); layout() }

    private fun launch(intent: Intent, fallback: Intent? = null) {
        try { startActivity(intent) } catch (_: ActivityNotFoundException) {
            if (fallback != null) launch(fallback) else Toast.makeText(this, "This settings panel is unavailable on your device.", Toast.LENGTH_LONG).show()
        }
    }

    private fun applySurface() {
        preview.hud = when (surface) { Surface.HOME -> Hud.NONE; Surface.LOCK -> Hud.LOCK; Surface.AOD -> Hud.LOCK; Surface.SAVER -> Hud.FULL }
        preview.outline = surface == Surface.AOD || (surface == Surface.SAVER && Settings.dreamOutline(this))
        preview.contentDescription = "Rescue preview, ${surface.label}, $level percent, " + RescueState(level, charging, dark).status
    }

    private fun layout() {
        if (::preview.isInitialized) { preview.active = false; (preview.parent as? ViewGroup)?.removeView(preview) }
        val wide = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
        val root = LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(page)
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left + dp(16), bars.top + dp(8), bars.right + dp(16), bars.bottom + dp(10)); insets
        }
        val sceneColumn = column()
        root.addView(sceneColumn, if (wide) LinearLayout.LayoutParams(0, -1, 1f) else LinearLayout.LayoutParams(-1, 0, 1f))

        val head = row()
        head.addView(ImageView(this).apply { setImageResource(R.drawable.ic_rescue); background = bg(0xff10121f.toInt(), 10); clipToOutline = true }, dp(36), dp(36))
        head.addView(space(10))
        val titles = column()
        titles.addView(label("Vertical Rescue", 21f, ink, true))
        titles.addView(space(3))
        titles.addView(label("Live wallpaper · Screen saver · Always-on", 11.5f, muted))
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        sceneColumn.addView(head, -1, dp(54)); sceneColumn.addView(space(6))

        val frame = FrameLayout(this).apply {
            background = bg(if (dark) 0xff020206.toInt() else 0xfff8fafc.toInt(), 24); clipToOutline = true
            foreground = bg(Color.TRANSPARENT, 24, edge)
        }
        if (!::preview.isInitialized) preview = RescueView(this) { RescueState(level, charging, dark) }.apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        frame.addView(preview)
        // Surface switcher floats over the top of the preview.
        val tabs = row().apply { background = bg(if (dark) 0xcc0b0d16.toInt() else 0xddffffff.toInt(), 16, edge); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        for (s in Surface.entries) {
            equal(tabs, button(s.label, if (s == surface) 2 else 3) { surface = s; layout() }.apply {
                if (s != surface) { background = null; setTextColor(muted) }; textSize = 12.5f
                contentDescription = "Preview ${s.label}"
            }, 34)
        }
        frame.addView(tabs, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(dp(10), dp(10), dp(10), 0) })
        sceneColumn.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

        val controls = column()
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(controls) }
        if (wide) { root.addView(space(16)); root.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f)) }
        else {
            val available = resources.configuration.screenHeightDp
            root.addView(scroll, LinearLayout.LayoutParams(-1, if (available < 720) dp((available * .42f).toInt()) else -2))
        }
        controls.addView(space(12))

        // Rescue triggers: exactly what plays on lock and unlock.
        val rescue = row(); controls.addView(rescue)
        equal(rescue, button("▶  Lock: dive catch") { preview.play(Rescue.CATCH) }, 46); gapH(rescue)
        equal(rescue, button("▶  Unlock: web rescue") { preview.play(Rescue.WEB) }, 46)
        controls.addView(space(10))

        val sim = card(); controls.addView(sim)
        val batteryRow = row()
        batteryRow.addView(label("Preview battery", 14f, ink, true), LinearLayout.LayoutParams(0, -2, 1f))
        val value = label("$level%", 14f, accent, true); batteryRow.addView(value); sim.addView(batteryRow)
        sim.addView(SeekBar(this).apply {
            max = 100; progress = level; contentDescription = "Simulated battery level"
            progressTintList = ColorStateList.valueOf(accent); thumbTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(edge)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { level = p; value.text = "$p%"; applySurface() }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }, -1, dp(40))
        sim.addView(label("Full battery pulls them together · draining pulls them apart", 11.5f, muted))
        sim.addView(space(10))
        val choices = row(); sim.addView(choices)
        val powerBtn = button(if (charging) "⚡ Charging" else "Unplugged") {}
        powerBtn.setOnClickListener { charging = !charging; powerBtn.text = if (charging) "⚡ Charging" else "Unplugged"; applySurface() }
        equal(choices, powerBtn, 44); gapH(choices)
        val themeName = when (Settings.theme(this)) { Settings.THEME_DARK -> "Dark"; Settings.THEME_LIGHT -> "Light"; else -> "System" }
        equal(choices, button("Theme: $themeName") {
            Settings.setTheme(this, (Settings.theme(this) + 1) % 3); layout()
        }.apply { contentDescription = "Appearance $themeName. Tap to change." }, 44)
        controls.addView(space(10))

        val prefs = card(); controls.addView(prefs)
        fun toggle(title: String, note: String, get: () -> Boolean, set: (Boolean) -> Unit) {
            val r = row()
            val texts = column()
            texts.addView(label(title, 14f, ink, true)); texts.addView(space(3)); texts.addView(label(note, 11.5f, muted))
            r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(Switch(this).apply {
                isChecked = get(); contentDescription = title
                thumbTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, if (dark) 0xff9aa1b5.toInt() else Color.WHITE))
                trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent and 0x66ffffff, edge))
                setOnCheckedChangeListener { _, v -> set(v); applySurface() }
            })
            prefs.addView(r, -1, -2); prefs.addView(space(10))
        }
        toggle("Battery % on lock screen", "Never shown on the home screen, so app icons stay clear", { Settings.lockHud(this) }, { Settings.setLockHud(this, it) })
        toggle("Outline screen saver", "Charging screen saver uses the white always-on outline", { Settings.dreamOutline(this) }, { Settings.setDreamOutline(this, it) })
        controls.addView(space(10))

        val setup = row(); controls.addView(setup)
        equal(setup, button("Set wallpaper", 1) {
            launch(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, SpideyWallpaperService::class.java)),
                Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        }, 50); gapH(setup)
        equal(setup, button("Screen saver") { launch(Intent(SystemSettings.ACTION_DREAM_SETTINGS), Intent(SystemSettings.ACTION_DISPLAY_SETTINGS)) }, 50)
        controls.addView(space(8))
        controls.addView(label("Tip: choose “Home and lock screen” so the lock catch and unlock rescue both play.", 11.5f, muted).apply { gravity = Gravity.CENTER; setPadding(dp(8), 0, dp(8), 0) }, -1, -2)
        controls.addView(space(6))

        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(
            if (dark) 0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        root.requestApplyInsets()
        applySurface()
        preview.active = true
    }

    override fun onResume() { super.onResume(); if (::preview.isInitialized) preview.active = true }
    override fun onPause() { preview.active = false; super.onPause() }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out); out.putInt("level", level); out.putBoolean("charging", charging); out.putInt("surface", surface.ordinal)
    }
}
