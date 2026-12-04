package studio.verticalrescue

import android.content.*
import android.content.res.Configuration
import android.graphics.Canvas
import android.os.BatteryManager
import android.os.SystemClock
import android.view.View

/** Live battery readings plus the user's appearance choices (shared by all three surfaces). */
internal class PowerSource(private val context: Context) {
    private val prefs = Settings.of(context)
    private var level = 0
    private var plugged = false
    private var started = false
    val dark: Boolean get() = Settings.isDark(context)
    val state: RescueState get() = RescueState(level, plugged, dark)
    private fun read(intent: Intent?) {
        if (intent == null) return
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        level = (intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale).coerceIn(0, 100)
        plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }
    private val receiver = object : BroadcastReceiver() { override fun onReceive(c: Context?, intent: Intent?) { read(intent) } }
    fun start() { if (!started) { read(context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)); started = true } }
    fun stop() { if (started) { context.unregisterReceiver(receiver); started = false } }
    /** One-shot read without keeping a receiver registered. */
    fun snapshot(): RescueState { read(context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))); return state }
}

internal object Settings {
    const val THEME_SYSTEM = 0
    const val THEME_DARK = 1
    const val THEME_LIGHT = 2
    fun of(context: Context): SharedPreferences = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    fun theme(context: Context): Int = of(context).getInt("theme", THEME_SYSTEM)
    fun setTheme(context: Context, value: Int) = of(context).edit().putInt("theme", value).apply()
    fun isDark(context: Context): Boolean = when (theme(context)) {
        THEME_DARK -> true
        THEME_LIGHT -> false
        else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
    fun lockHud(context: Context) = of(context).getBoolean("lock_hud", true)
    fun setLockHud(context: Context, value: Boolean) = of(context).edit().putBoolean("lock_hud", value).apply()
    /** Screen saver style: full colour, or the white always-on outline. */
    fun dreamOutline(context: Context) = of(context).getBoolean("dream_outline", false)
    fun setDreamOutline(context: Context, value: Boolean) = of(context).edit().putBoolean("dream_outline", value).apply()
}

internal class RescueView(context: Context, private val model: () -> RescueState) : View(context) {
    private val renderer = SpideyNeonRenderer(context)
    val motion = RescueMotion()
    private val effect = RescueMotion.Effect()
    var hud = Hud.FULL
    var outline = false
        set(value) { field = value; invalidate() }
    var active = false
        set(value) { field = value; if (value) invalidate() }
    fun play(kind: Rescue) { motion.trigger(kind, SystemClock.uptimeMillis()); invalidate() }
    override fun onDraw(canvas: Canvas) {
        motion.sample(SystemClock.uptimeMillis(), effect)
        val drift = if (outline) ((SystemClock.uptimeMillis() / 60000L) % 5 - 2) / 2f else 0f
        renderer.draw(canvas, model(), hud = hud, rescue = effect.kind, progress = effect.progress, outline = outline, drift = drift)
        if (active && isShown && windowVisibility == VISIBLE) {
            // Always-on outline is static between minute drifts; only rescues animate it.
            if (outline && !motion.busy) postInvalidateDelayed(1000L) else postInvalidateOnAnimation()
        }
    }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); if (visibility == VISIBLE) invalidate() }
}
