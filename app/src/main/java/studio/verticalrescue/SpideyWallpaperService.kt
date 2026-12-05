package studio.verticalrescue

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.*
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.widget.Toast

/**
 * Pixel 10 Pro Home & Lock Screen Live Wallpaper Service.
 *
 * Key engineering guarantees:
 * - Each Engine (Home, Lock, Picker Preview) owns its own RescueMotion timeline so Lock and Home
 *   surfaces never steal or cancel each other's choreographies during keyguard transitions.
 * - Uses Engine.wallpaperFlags (API 34+) alongside KeyguardManager so Lock-Screen-only AND
 *   Home+Lock setups frame the rescue cleanly inside Pixel 10 Pro's safe zones.
 * - Triggers Rescue.CATCH on screen wake, Rescue.WEB on unlock, and Rescue.SURGE the instant a
 *   USB-C / Qi2 charger is connected!
 */
class SpideyWallpaperService : WallpaperService() {
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val engines = mutableSetOf<RescueEngine>()

    private val lockEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = SystemClock.uptimeMillis()
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> engines.forEach { it.onScreenOff() }
                Intent.ACTION_SCREEN_ON -> engines.forEach { it.onScreenWake(now) }
                Intent.ACTION_USER_PRESENT -> engines.forEach { it.onUserUnlocked(now) }
            }
        }
    }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        engines.forEach { it.onPrefsChanged() }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(lockEvents, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }, Context.RECEIVER_NOT_EXPORTED)
        Settings.of(this).registerOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onDestroy() {
        Settings.of(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        try { unregisterReceiver(lockEvents) } catch (_: IllegalArgumentException) {}
        super.onDestroy()
    }

    override fun onCreateEngine(): Engine = RescueEngine()

    private inner class RescueEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val renderer = SpideyNeonRenderer(this@SpideyWallpaperService)
        private val motion = RescueMotion()
        private val effect = RescueMotion.Effect()
        private val tilt = TiltTracker(this@SpideyWallpaperService)
        private val source = PowerSource(this@SpideyWallpaperService) {
            // Instant plasma surge animation whenever the user plugs in their Pixel 10 Pro!
            motion.trigger(Rescue.SURGE, SystemClock.uptimeMillis())
            kick()
        }

        private var offset = 0
        private var visible = false
        private var surfaceReady = false
        private var ambient = false
        private var lastDark: Boolean? = null
        private var scheduled = false
        private var previewPlayed = false

        private val tick = Runnable { scheduled = false; drawFrame() }
        private val vsync = Choreographer.FrameCallback { scheduled = false; drawFrame() }
        private val gestureDetector = GestureDetector(
            this@SpideyWallpaperService,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (isPreview || isShowingOnLockScreen() || dozing()) return false
                    if (!Settings.doubleTapLock(this@SpideyWallpaperService)) return false
                    if (!SpideyLockAccessibilityService.lockScreen()) {
                        Toast.makeText(
                            this@SpideyWallpaperService,
                            "Enable “Vertical Rescue · Double-Tap Lock” in Accessibility settings",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    return true
                }
            }
        )

        private fun isDedicatedLockEngine(): Boolean {
            val flags = wallpaperFlags
            return (flags and WallpaperManager.FLAG_LOCK) != 0 && (flags and WallpaperManager.FLAG_SYSTEM) == 0
        }

        private fun isShowingOnLockScreen(): Boolean = when {
            isDedicatedLockEngine() -> true
            isPreview -> (wallpaperFlags and WallpaperManager.FLAG_LOCK) != 0
            else -> keyguard.isKeyguardLocked
        }

        private fun dozing() = ambient || !power.isInteractive

        fun onScreenOff() {
            motion.reset()
            syncSensors()
            kick()
        }

        fun onScreenWake(now: Long) {
            if (isShowingOnLockScreen()) motion.trigger(Rescue.CATCH, now)
            kick()
        }

        fun onUserUnlocked(now: Long) {
            if (!isDedicatedLockEngine()) motion.trigger(Rescue.WEB, now)
            kick()
        }

        fun onPrefsChanged() {
            notifyColorsChanged()
            syncSensors()
            kick()
        }

        fun kick() {
            if (visible && surfaceReady) {
                cancel()
                drawFrame()
            }
        }

        private fun cancel() {
            handler.removeCallbacks(tick)
            Choreographer.getInstance().removeFrameCallback(vsync)
            scheduled = false
        }

        private fun syncSensors() {
            val enableTilt = visible && surfaceReady && !dozing() &&
                Settings.tiltParallax(this@SpideyWallpaperService) &&
                !Settings.reducedMotion(this@SpideyWallpaperService)
            tilt.setActive(enableTilt)
        }

        private fun drawFrame() {
            if (!surfaceReady || !surfaceHolder.surface.isValid) return
            val now = SystemClock.uptimeMillis()
            val state = source.state
            if (lastDark != state.dark) {
                lastDark = state.dark
                notifyColorsChanged()
            }

            val reduced = Settings.reducedMotion(this@SpideyWallpaperService)
            val isDoze = !isPreview && dozing()
            val onLock = isShowingOnLockScreen()

            if (visible && !isDoze && !reduced) {
                motion.sample(now, effect)
            } else {
                effect.kind = null
                effect.progress = 0f
            }
            tilt.step(now)

            val hud = when {
                isDoze -> Hud.LOCK
                onLock && Settings.lockHud(this@SpideyWallpaperService) -> Hud.LOCK
                else -> Hud.NONE
            }

            try {
                val canvas = surfaceHolder.lockHardwareCanvas()
                try {
                    val viewport = if (isPreview) canvas.width else minOf(canvas.width, resources.displayMetrics.widthPixels)
                    canvas.save()
                    canvas.translate((-offset).coerceIn(0, (canvas.width - viewport).coerceAtLeast(0)).toFloat(), 0f)
                    renderer.draw(
                        c = canvas,
                        state = state,
                        width = viewport,
                        height = canvas.height,
                        hud = hud,
                        rescue = effect.kind,
                        progress = effect.progress,
                        aodTarget = if (isDoze) 1f else 0f,
                        tiltX = tilt.x,
                        tiltY = tilt.y,
                        showClock = isDoze && Settings.aodClock(this@SpideyWallpaperService),
                        showGuides = false,
                        reducedMotion = reduced
                    )
                    canvas.restore()
                } finally {
                    surfaceHolder.unlockCanvasAndPost(canvas)
                }
            } catch (_: IllegalStateException) {
            } catch (_: IllegalArgumentException) {
            }

            schedule(isDoze, reduced, state.charging)
        }

        private fun schedule(isDoze: Boolean, reduced: Boolean, charging: Boolean) {
            if (!visible || !surfaceReady || scheduled) return
            scheduled = true
            when {
                isDoze -> handler.postDelayed(tick, 30_000L)
                reduced && !renderer.transitioning -> handler.postDelayed(tick, 2_000L)
                motion.busy || renderer.transitioning -> Choreographer.getInstance().postFrameCallback(vsync)
                // Smooth 60fps during active Lock Screen charging plasma pulses; power-thrifty 30fps on Home idle
                charging && isShowingOnLockScreen() -> handler.postDelayed(tick, 16L)
                else -> handler.postDelayed(tick, 33L)
            }
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setOffsetNotificationsEnabled(true)
            setTouchEventsEnabled(true)
            engines += this
        }

        override fun onTouchEvent(event: MotionEvent) {
            gestureDetector.onTouchEvent(event)
            super.onTouchEvent(event)
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            val now = SystemClock.uptimeMillis()
            when (action) {
                "android.wallpaper.wakingup" -> onScreenWake(now)
                "android.wallpaper.keyguardgoingaway" -> onUserUnlocked(now)
                "android.wallpaper.goingtosleep" -> onScreenOff()
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        @Suppress("unused")
        fun onAmbientModeChanged(inAmbientMode: Boolean, animationDuration: Long) {
            ambient = inAmbientMode
            syncSensors()
            kick()
        }

        override fun onComputeColors(): WallpaperColors {
            val dark = Settings.isDark(this@SpideyWallpaperService)
            val hints = if (dark) WallpaperColors.HINT_SUPPORTS_DARK_THEME
            else WallpaperColors.HINT_SUPPORTS_DARK_TEXT
            return if (dark) {
                WallpaperColors(
                    Color.valueOf(0xff080a14.toInt()),
                    Color.valueOf(0xffff2452.toInt()),
                    Color.valueOf(0xff38bdf8.toInt()),
                    hints
                )
            } else {
                WallpaperColors(
                    Color.valueOf(0xfff8fafc.toInt()),
                    Color.valueOf(0xffe11d48.toInt()),
                    Color.valueOf(0xff0284c7.toInt()),
                    hints
                )
            }
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPixels: Int, yPixels: Int) {
            offset = xPixels
        }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            syncSensors()
            if (isVisible) {
                source.start()
                if (isPreview && !previewPlayed) {
                    previewPlayed = true
                    motion.trigger(Rescue.CATCH, SystemClock.uptimeMillis())
                }
                cancel()
                drawFrame()
            } else {
                cancel()
                source.stop()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceReady = true
            syncSensors()
            cancel()
            drawFrame()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            cancel()
            drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
            syncSensors()
            cancel()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            engines -= this
            visible = false
            surfaceReady = false
            tilt.setActive(false)
            cancel()
            source.stop()
            super.onDestroy()
        }
    }
}
