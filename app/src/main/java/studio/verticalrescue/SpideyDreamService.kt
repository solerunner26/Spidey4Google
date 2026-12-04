package studio.verticalrescue

import android.service.dreams.DreamService

/** Charging / docked screen saver. Plays the catch as it starts; optional always-on outline style. */
class SpideyDreamService : DreamService() {
    private lateinit var source: PowerSource
    private lateinit var scene: RescueView
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false; isFullscreen = true; isScreenBright = false
        source = PowerSource(this)
        scene = RescueView(this) { source.state }
        scene.outline = Settings.dreamOutline(this)
        setContentView(scene)
    }
    override fun onDreamingStarted() {
        super.onDreamingStarted(); source.start(); scene.active = true
        if (!scene.outline) scene.play(Rescue.CATCH)
    }
    override fun onDreamingStopped() { scene.active = false; source.stop(); super.onDreamingStopped() }
    override fun onDetachedFromWindow() { if (::source.isInitialized) source.stop(); super.onDetachedFromWindow() }
}
