package studio.verticalrescue

import android.content.*
import android.content.res.Configuration
import android.graphics.Canvas
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import android.view.View
import kotlin.math.exp

/** Live battery & charging telemetry, plus plug-in transition callback for instant surge animation. */
internal class PowerSource(
    private val context: Context,
    private val onChargerConnected: (() -> Unit)? = null
) {
    private var level = 72
    private var plugged = false
    private var plugKind = ""
    private var started = false
    private var initialized = false

    val dark: Boolean get() = Settings.isDark(context)
    val state: RescueState get() = RescueState(level, plugged, dark, plugKind)

    private fun read(intent: Intent?, notifyPlug: Boolean) {
        if (intent == null) return
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        level = (intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale).coerceIn(0, 100)
        val rawPlug = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val nowPlugged = rawPlug != 0
        plugKind = when (rawPlug) {
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "QI WIRELESS"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "PIXEL DOCK"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB-C"
            BatteryManager.BATTERY_PLUGGED_AC -> "FAST CHARGE"
            else -> ""
        }
        val wasPlugged = plugged
        plugged = nowPlugged
        if (initialized && notifyPlug && !wasPlugged && nowPlugged) {
            onChargerConnected?.invoke()
        }
        initialized = true
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) = read(intent, notifyPlug = true)
    }

    fun start() {
        if (!started) {
            val sticky = context.registerReceiver(
                receiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                Context.RECEIVER_NOT_EXPORTED
            )
            read(sticky, notifyPlug = false)
            started = true
        }
    }

    fun stop() {
        if (started) {
            try { context.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
            started = false
        }
    }

    /** One-shot battery read without keeping a receiver registered. */
    fun snapshot(): RescueState {
        read(context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)), notifyPlug = false)
        return state
    }
}

/** Shared user customization across Live Wallpaper, Screen Saver, Charging AOD, and Studio Preview. */
internal object Settings {
    const val THEME_SYSTEM = 0
    const val THEME_DARK = 1
    const val THEME_LIGHT = 2

    /** Smart Hybrid: 20s Full Gemini Neon showcase -> smooth cross-dissolve to True Black Charging AOD. */
    const val SAVER_HYBRID = 0
    /** Pure OLED True Black Charging AOD (>93% pixels off, bi-chromatic neon line art + Pixel clock). */
    const val SAVER_AOD = 1
    /** Full volumetric 3D-lit Gemini Neon screen saver continuously while docked/charging. */
    const val SAVER_NEON = 2

    fun of(context: Context): SharedPreferences =
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    fun theme(context: Context): Int = of(context).getInt("theme", THEME_SYSTEM)
    fun setTheme(context: Context, value: Int) = of(context).edit().putInt("theme", value).apply()

    fun isDark(context: Context): Boolean = when (theme(context)) {
        THEME_DARK -> true
        THEME_LIGHT -> false
        else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun lockHud(context: Context): Boolean = of(context).getBoolean("lock_hud", true)
    fun setLockHud(context: Context, value: Boolean) = of(context).edit().putBoolean("lock_hud", value).apply()

    fun saverMode(context: Context): Int = {
        val prefs = of(context)
        if (prefs.contains("saver_mode")) prefs.getInt("saver_mode", SAVER_HYBRID)
        else if (prefs.getBoolean("dream_outline", false)) SAVER_AOD
        else SAVER_HYBRID
    }()

    fun setSaverMode(context: Context, value: Int) =
        of(context).edit().putInt("saver_mode", value.coerceIn(0, 2)).apply()

    fun tiltParallax(context: Context): Boolean = of(context).getBoolean("tilt_parallax", true)
    fun setTiltParallax(context: Context, value: Boolean) =
        of(context).edit().putBoolean("tilt_parallax", value).apply()

    /** Digital clock on Charging AOD / Screen Saver — OFF by default so pure Spidey art is shown. */
    fun aodClock(context: Context): Boolean = of(context).getBoolean("aod_clock", false)
    fun setAodClock(context: Context, value: Boolean) =
        of(context).edit().putBoolean("aod_clock", value).apply()

    /** Double-tap empty Home Screen wallpaper to lock screen via Accessibility GLOBAL_ACTION_LOCK_SCREEN. */
    fun doubleTapLock(context: Context): Boolean = of(context).getBoolean("double_tap_lock", true)
    fun setDoubleTapLock(context: Context, value: Boolean) =
        of(context).edit().putBoolean("double_tap_lock", value).apply()

    /** Respects Android system Accessibility -> Remove Animations. */
    fun reducedMotion(context: Context): Boolean = try {
        AndroidSettings.Global.getFloat(context.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    } catch (_: Throwable) {
        false
    }
}

/**
 * Low-power gravity tilt tracker with critically-damped spring smoothing for subtle 2.5D depth
 * parallax and 3D suit normal-map specular response on Pixel 10 Pro. Automatically unregisters
 * whenever invisible, disabled, or in AOD.
 */
internal class TiltTracker(context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(SensorManager::class.java)
    private val gravitySensor: Sensor? =
        sensorManager?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var registered = false
    private var targetX = 0f
    private var targetY = 0f
    private var lastStep = 0L

    var x = 0f
        private set
    var y = 0f
        private set

    fun setActive(enable: Boolean) {
        if (enable == registered || gravitySensor == null || sensorManager == null) {
            if (!enable) { targetX = 0f; targetY = 0f }
            return
        }
        if (enable) {
            registered = sensorManager.registerListener(this, gravitySensor, SensorManager.SENSOR_DELAY_UI)
        } else {
            sensorManager.unregisterListener(this)
            registered = false
            targetX = 0f
            targetY = 0f
        }
    }

    fun step(nowMs: Long) {
        val dt = if (lastStep == 0L) 16f else (nowMs - lastStep).coerceIn(1L, 80L).toFloat()
        lastStep = nowMs
        val k = 1f - exp(-dt / 145f)
        x += (targetX - x) * k
        y += (targetY - y) * k
    }

    override fun onSensorChanged(event: SensorEvent) {
        // Normalise gentle handheld tilt into [-1, 1] around comfortable 45-degree holding posture
        targetX = (-event.values[0] / 6.5f).coerceIn(-1f, 1f)
        targetY = ((event.values[1] - 5.5f) / 6.5f).coerceIn(-1f, 1f)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

/** Interactive / Dream canvas view used by both MainActivity Studio and SpideyDreamService. */
internal class RescueView(context: Context, private val model: () -> RescueState) : View(context) {
    private val renderer = SpideyNeonRenderer(context)
    private val tilt = TiltTracker(context)
    val motion = RescueMotion()
    private val effect = RescueMotion.Effect()

    var hud = Hud.FULL
        set(value) { field = value; invalidate() }
    var aodTarget = 0f
        set(value) { field = value.coerceIn(0f, 1f); syncSensors(); invalidate() }
    var showClock = false
        set(value) { field = value; invalidate() }
    var showSafeZoneGuides = false
        set(value) { field = value; invalidate() }
    var active = false
        set(value) { field = value; syncSensors(); if (value) invalidate() }

    private fun syncSensors() {
        val wantTilt = active && isShown && aodTarget < 0.8f &&
            Settings.tiltParallax(context) && !Settings.reducedMotion(context)
        tilt.setActive(wantTilt)
    }

    fun play(kind: Rescue) {
        motion.trigger(kind, SystemClock.uptimeMillis())
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val reduced = Settings.reducedMotion(context)
        if (!reduced) motion.sample(now, effect) else { effect.kind = null; effect.progress = 0f }
        tilt.step(now)

        renderer.draw(
            c = canvas,
            state = model(),
            width = width,
            height = height,
            hud = hud,
            rescue = effect.kind,
            progress = effect.progress,
            aodTarget = aodTarget,
            tiltX = tilt.x,
            tiltY = tilt.y,
            showClock = showClock,
            showGuides = showSafeZoneGuides,
            reducedMotion = reduced
        )

        if (active && isShown && windowVisibility == VISIBLE) {
            if (aodTarget >= 0.99f && !motion.busy && !renderer.transitioning) {
                // Charging AOD refreshes gently (once per second while charging for subtle pulse, or 15s unplugged)
                val delay = if (model().charging && !reduced) 900L else 15_000L
                postInvalidateDelayed(delay)
            } else {
                postInvalidateOnAnimation()
            }
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        syncSensors()
        if (visibility == VISIBLE) invalidate()
    }

    override fun onDetachedFromWindow() {
        tilt.setActive(false)
        super.onDetachedFromWindow()
    }
}
