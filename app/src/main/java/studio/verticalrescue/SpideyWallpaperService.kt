package studio.verticalrescue

import android.app.KeyguardManager
import android.app.WallpaperColors
import android.content.*
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.SurfaceHolder

/**
 * Home + lock screen live wallpaper.
 *  - Waking to the lock screen plays the dive-and-catch rescue.
 *  - Unlocking plays the web-shot rescue on the home screen.
 *  - When the display is dozing (always-on), only the white outline is drawn.
 *  - Battery text appears on the lock screen only, never over home-screen app icons.
 */
class SpideyWallpaperService : WallpaperService() {
    private val motion = RescueMotion()
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val engines = mutableSetOf<RescueEngine>()

    private fun locked() = keyguard.isKeyguardLocked
    private fun wake(now: Long) { if (locked()) motion.trigger(Rescue.CATCH, now); engines.forEach { it.kick() } }
    private fun unlock(now: Long) { motion.trigger(Rescue.WEB, now); engines.forEach { it.kick() } }

    private val lockEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val now = SystemClock.uptimeMillis()
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> { motion.reset(); engines.forEach { it.kick() } }
                Intent.ACTION_SCREEN_ON -> wake(now)
                Intent.ACTION_USER_PRESENT -> unlock(now)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(lockEvents, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }, Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onDestroy() { unregisterReceiver(lockEvents); super.onDestroy() }
    override fun onCreateEngine(): Engine = RescueEngine()

    private inner class RescueEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val renderer = SpideyNeonRenderer(this@SpideyWallpaperService)
        private val source = PowerSource(this@SpideyWallpaperService)
        private val effect = RescueMotion.Effect()
        private var offset = 0
        private var visible = false
        private var surfaceReady = false
        private var ambient = false
        private var lastDark: Boolean? = null
        private var scheduled = false
        private val tick = Runnable { scheduled = false; drawFrame() }
        private val vsync = Choreographer.FrameCallback { scheduled = false; drawFrame() }

        fun kick() { if (visible && surfaceReady) { cancel(); drawFrame() } }

        private fun cancel() {
            handler.removeCallbacks(tick)
            Choreographer.getInstance().removeFrameCallback(vsync)
            scheduled = false
        }

        private fun dozing() = ambient || !power.isInteractive

        private fun drawFrame() {
            if (!surfaceReady || !surfaceHolder.surface.isValid) return
            val now = SystemClock.uptimeMillis()
            val state = source.state
            if (lastDark != state.dark) { lastDark = state.dark; notifyColorsChanged() }
            val outline = !isPreview && dozing()
            val lock = !isPreview && locked()
            if (!isPreview && visible && !outline) motion.sample(now, effect) else { effect.kind = null; effect.progress = 0f }
            val hud = when {
                outline -> Hud.LOCK
                lock && Settings.lockHud(this@SpideyWallpaperService) -> Hud.LOCK
                else -> Hud.NONE
            }
            try {
                val canvas = surfaceHolder.lockHardwareCanvas()
                try {
                    // Launchers sometimes request a scrolling surface wider than the display.
                    val viewport = if (isPreview) canvas.width else minOf(canvas.width, resources.displayMetrics.widthPixels)
                    canvas.save()
                    canvas.translate((-offset).coerceIn(0, canvas.width - viewport).toFloat(), 0f)
                    val drift = if (outline) ((now / 60000L) % 5 - 2) / 2f else 0f
                    renderer.draw(canvas, state, viewport, canvas.height, hud, effect.kind, effect.progress, outline, drift)
                    canvas.restore()
                } finally { surfaceHolder.unlockCanvasAndPost(canvas) }
            } catch (_: IllegalStateException) { /* Surface teardown can race a frame. */ }
            catch (_: IllegalArgumentException) { /* Invalidated surface. */ }
            schedule(outline)
        }

        private fun schedule(outline: Boolean) {
            if (!visible || !surfaceReady || scheduled) return
            scheduled = true
            when {
                outline -> handler.postDelayed(tick, 60_000L)                    // always-on: one frame a minute
                motion.busy -> Choreographer.getInstance().postFrameCallback(vsync) // rescues: full display rate
                else -> handler.postDelayed(tick, 33L)                            // idle sway: ~30 fps
            }
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder); setOffsetNotificationsEnabled(true); engines += this
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            val now = SystemClock.uptimeMillis()
            when (action) {
                "android.wallpaper.wakingup" -> wake(now)
                "android.wallpaper.keyguardgoingaway" -> unlock(now)
                "android.wallpaper.goingtosleep" -> { motion.reset(); kick() }
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        /** Called by the system on devices that let wallpapers render the always-on display. */
        @Suppress("unused")
        fun onAmbientModeChanged(inAmbientMode: Boolean, animationDuration: Long) {
            ambient = inAmbientMode
            kick()
        }

        override fun onComputeColors(): WallpaperColors {
            val dark = Settings.isDark(this@SpideyWallpaperService)
            val hints = if (dark) WallpaperColors.HINT_SUPPORTS_DARK_THEME else WallpaperColors.HINT_SUPPORTS_DARK_TEXT
            return if (dark) WallpaperColors(Color.valueOf(0xff0b0d18.toInt()), Color.valueOf(0xffe11d48.toInt()), Color.valueOf(0xff0284c7.toInt()), hints)
            else WallpaperColors(Color.valueOf(0xfff8fafc.toInt()), Color.valueOf(0xffe11d48.toInt()), Color.valueOf(0xff0284c7.toInt()), hints)
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPixels: Int, yPixels: Int) { offset = xPixels }

        override fun onVisibilityChanged(isVisible: Boolean) {
            visible = isVisible
            if (isVisible) { source.start(); cancel(); drawFrame() } else { cancel(); source.stop() }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height); surfaceReady = true; cancel(); drawFrame()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) { cancel(); drawFrame() }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { surfaceReady = false; cancel(); super.onSurfaceDestroyed(holder) }
        override fun onDestroy() { engines -= this; visible = false; surfaceReady = false; cancel(); source.stop(); super.onDestroy() }
    }
}
