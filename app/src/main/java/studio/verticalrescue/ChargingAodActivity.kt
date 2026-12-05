package studio.verticalrescue

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/**
 * Dedicated True-Black OLED Charging AOD Activity.
 * Useful when you want Spidey Charging AOD immediately (e.g., via Pixel Quick Settings Tile or
 * the Studio "Launch AOD" button) without Pixel's SystemUI digital clock taking over.
 * Double-tap anywhere to exit cleanly.
 */
class ChargingAodActivity : Activity() {
    private lateinit var source: PowerSource
    private lateinit var scene: RescueView
    private lateinit var gestureDetector: GestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Low-nit OLED ambient brightness to save battery & protect Pixel 10 Pro display
        window.attributes = window.attributes.apply { screenBrightness = 0.09f }

        source = PowerSource(this)
        scene = RescueView(this) { source.state }.apply {
            hud = Hud.LOCK
            aodTarget = 1f
            showClock = Settings.aodClock(this@ChargingAodActivity)
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                finish()
                return true
            }
        })
        scene.setOnTouchListener { _, ev ->
            gestureDetector.onTouchEvent(ev)
            true
        }
        setContentView(scene)

        window.insetsController?.let { ctrl ->
            ctrl.hide(WindowInsets.Type.systemBars())
            ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onResume() {
        super.onResume()
        source.start()
        scene.showClock = Settings.aodClock(this)
        scene.active = true
    }

    override fun onPause() {
        scene.active = false
        source.stop()
        super.onPause()
    }
}

/** Pixel Quick Settings Tile to launch True-Black Spidey Charging AOD in one tap. */
class SpideyAodTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = "Spidey AOD"
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, ChargingAodActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivityAndCollapse(
            android.app.PendingIntent.getActivity(
                this,
                3201,
                intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
        )
    }
}
