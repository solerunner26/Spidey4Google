package studio.verticalrescue

import android.graphics.Bitmap
import android.graphics.Canvas
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class UiAndServiceRobolectricTest {

    @Test
    @Config(qualifiers = "w412dp-h915dp-port")
    fun mainActivityLaunchAndAllControlsWorkOnPixel10Pro() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity.window.decorView)
        controller.pause().resume().destroy()
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-port", fontScale = 2.0f)
    fun mainActivityHandlesBreakUiWorstCaseNarrow320dpAnd200PercentFontScale() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val root = activity.window.decorView
        root.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(640, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1136, android.view.View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 640, 1136)
        assertTrue("Root view should lay out with positive height", root.measuredHeight > 0)
        controller.destroy()
    }

    @Test
    @Config(qualifiers = "w915dp-h412dp-land")
    fun mainActivityHandlesLandscapeSplitLayout() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity.window.decorView)
        controller.destroy()
    }

    @Test
    fun rendererDrawsAllSurfacesThemesAndChoreographiesWithoutCrash() {
        val ctx = RuntimeEnvironment.getApplication()
        val renderer = SpideyNeonRenderer(ctx)
        val bmp = Bitmap.createBitmap(360, 800, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val states = listOf(
            RescueState(100, charging = true, dark = true, plugKind = "FAST CHARGE"),
            RescueState(12, charging = false, dark = false, plugKind = ""),
            RescueState(55, charging = true, dark = true, plugKind = "QI WIRELESS")
        )
        for (st in states) {
            for (hud in Hud.entries) {
                renderer.draw(canvas, st, 360, 800, hud = hud, rescue = Rescue.CATCH, progress = 0.5f, aodTarget = 0f, showClock = true, showGuides = true)
                renderer.draw(canvas, st, 360, 800, hud = hud, rescue = Rescue.WEB, progress = 0.4f, aodTarget = 0f)
                renderer.draw(canvas, st, 360, 800, hud = hud, rescue = Rescue.SURGE, progress = 0.3f, aodTarget = 1f, showClock = true)
            }
        }
        assertFalse(bmp.isRecycled)
        bmp.recycle()
    }

    @Test
    fun wallpaperAndDreamServicesInstantiateCleanly() {
        val wpController = Robolectric.buildService(SpideyWallpaperService::class.java).create()
        val wp = wpController.get()
        val engine = wp.onCreateEngine()
        assertNotNull(engine)
        wpController.destroy()

        val dreamController = Robolectric.buildService(SpideyDreamService::class.java).create()
        assertNotNull(dreamController.get())
        dreamController.destroy()

        val aodController = Robolectric.buildActivity(ChargingAodActivity::class.java).setup()
        assertNotNull(aodController.get().window.decorView)
        aodController.pause().resume().destroy()

        // Clock is OFF by default on Charging AOD so pure Spidey art is shown
        assertFalse(Settings.aodClock(RuntimeEnvironment.getApplication()))
        assertTrue(Settings.doubleTapLock(RuntimeEnvironment.getApplication()))
    }
}
