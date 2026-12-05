package studio.verticalrescue

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService

/**
 * Pixel 10 Pro Screen Saver & Automatic "Charging AOD" Service.
 *
 * Supports three modes configured in Vertical Rescue Studio (or via Pixel Screen Saver Settings gear):
 * - SAVER_HYBRID (Default): Plays 20s of vibrant 4K 3D-lit Gemini Neon Catch & Charge showcase, then
 *   smoothly cross-dissolves into True Black Bi-Chromatic Charging AOD (>93% pixels off + Pixel Clock
 + Lissajous OLED burn-in protection). Briefly blooms back into Neon celebration when hitting 100%!
 * - SAVER_AOD: Immediate True Black low-nit Charging AOD.
 * - SAVER_NEON: Continuous docked full-neon showpiece mode.
 */
class SpideyDreamService : DreamService() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var source: PowerSource
    private lateinit var scene: RescueView
    private var celebratedFull = false

    private val enterAodRunnable = Runnable {
        if (::scene.isInitialized && Settings.saverMode(this) == Settings.SAVER_HYBRID) {
            isScreenBright = false
            scene.aodTarget = 1f
        }
    }

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        applyMode(initial = false)
    }

    private fun applyMode(initial: Boolean) {
        if (!::scene.isInitialized) return
        handler.removeCallbacks(enterAodRunnable)
        scene.hud = Hud.FULL
        scene.showClock = Settings.aodClock(this)
        when (Settings.saverMode(this)) {
            Settings.SAVER_AOD -> {
                isScreenBright = false
                scene.aodTarget = 1f
            }
            Settings.SAVER_NEON -> {
                isScreenBright = true
                scene.aodTarget = 0f
                if (initial) scene.play(Rescue.CATCH)
            }
            else -> {
                // SAVER_HYBRID: start bright in Neon, play Catch, then settle into True Black Charging AOD after 20s
                isScreenBright = true
                scene.aodTarget = 0f
                if (initial) scene.play(Rescue.CATCH)
                handler.postDelayed(enterAodRunnable, 20_000L)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        source = PowerSource(this) {
            // Re-wake Neon showcase briefly if charger reconnects
            if (Settings.saverMode(this) != Settings.SAVER_AOD) {
                applyMode(initial = false)
                scene.play(Rescue.SURGE)
            }
        }
        scene = RescueView(this) {
            val st = source.state
            if (st.charging && st.level >= 100 && !celebratedFull && Settings.saverMode(this) == Settings.SAVER_HYBRID) {
                celebratedFull = true
                handler.removeCallbacks(enterAodRunnable)
                isScreenBright = true
                scene.aodTarget = 0f
                scene.play(Rescue.SURGE)
                handler.postDelayed(enterAodRunnable, 15_000L)
            } else if (st.level < 99) {
                celebratedFull = false
            }
            st
        }
        Settings.of(this).registerOnSharedPreferenceChangeListener(prefListener)
        applyMode(initial = false)
        setContentView(scene)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        source.start()
        scene.active = true
        applyMode(initial = true)
    }

    override fun onDreamingStopped() {
        handler.removeCallbacks(enterAodRunnable)
        scene.active = false
        source.stop()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(enterAodRunnable)
        Settings.of(this).unregisterOnSharedPreferenceChangeListener(prefListener)
        if (::source.isInitialized) source.stop()
        super.onDetachedFromWindow()
    }
}
