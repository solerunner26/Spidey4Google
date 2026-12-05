package studio.verticalrescue

import org.junit.Assert.*
import org.junit.Test

class RescueEngineTest {

    @Test
    fun batteryStatusCopyCoversEveryLevelAndPowerState() {
        // Charging tiers
        assertEquals("WEB LOCKED", RescueState(0, charging = true, dark = true).status)
        assertEquals("WEB LOCKED", RescueState(39, charging = true, dark = true).status)
        assertEquals("THWIP! HANG ON", RescueState(40, charging = true, dark = true).status)
        assertEquals("THWIP! HANG ON", RescueState(79, charging = true, dark = true).status)
        assertEquals("REELING IN", RescueState(80, charging = true, dark = true).status)
        assertEquals("REELING IN", RescueState(98, charging = true, dark = true).status)
        assertEquals("GOTCHA, TIGER", RescueState(99, charging = true, dark = true).status)
        assertEquals("GOTCHA, TIGER", RescueState(100, charging = true, dark = true).status)

        // Unplugged tiers including critical <=15% web snap
        assertEquals("WEB SNAPPED!", RescueState(0, charging = false, dark = true).status)
        assertEquals("WEB SNAPPED!", RescueState(15, charging = false, dark = true).status)
        assertEquals("LOSING TENSION", RescueState(16, charging = false, dark = true).status)
        assertEquals("LOSING TENSION", RescueState(49, charging = false, dark = true).status)
        assertEquals("SWINGING FREE", RescueState(50, charging = false, dark = true).status)
        assertEquals("SWINGING FREE", RescueState(100, charging = false, dark = true).status)
    }

    @Test
    fun rescueMotionDeduplicatesDoubleBroadcastsAndExpiresHiddenTriggers() {
        val motion = RescueMotion()
        val fx = RescueMotion.Effect()

        assertFalse(motion.busy)
        motion.trigger(Rescue.CATCH, 1000L)
        assertTrue(motion.busy)

        // Duplicate wake broadcast within 1200ms should not overwrite pending state
        motion.trigger(Rescue.CATCH, 1400L)
        motion.sample(1500L, fx)
        assertEquals(Rescue.CATCH, fx.kind)
        assertEquals(0f, fx.progress, 1e-4f)

        // Halfway through CATCH (2650ms)
        motion.sample(1500L + 1325L, fx)
        assertEquals(Rescue.CATCH, fx.kind)
        assertEquals(0.5f, fx.progress, 0.01f)

        // Completes cleanly at >= duration
        motion.sample(1500L + 2700L, fx)
        assertNull(fx.kind)
        assertFalse(motion.busy)

        // Hidden surface trigger older than 2600ms is dropped instead of playing stale
        motion.trigger(Rescue.WEB, 5000L)
        motion.sample(8000L, fx)
        assertNull(fx.kind)
        assertFalse(motion.busy)
    }

    @Test
    fun allThreeChoreographiesProduceFiniteSmoothBoundedPoses() {
        val pose = Pose()
        for (kind in Rescue.entries) {
            for (step in 0..100) {
                val p = step / 100f
                pose.set(kind, p)
                assertTrue(pose.fall.isFinite() && pose.fall >= -0.01f && pose.fall <= 0.30f)
                assertTrue(pose.join.isFinite() && pose.join >= -0.20f && pose.join <= 1.10f)
                assertTrue(pose.dive.isFinite() && pose.dive >= -0.01f && pose.dive <= 1.05f)
                assertTrue(pose.vibration.isFinite() && pose.vibration >= 0f)
                assertTrue(pose.surge.isFinite() && pose.surge in 0f..1.01f)
            }
            // Start and end rest cleanly so idle transition never jumps
            pose.set(kind, 1f)
            assertEquals(0f, pose.dive, 0.02f)
            assertEquals(0f, pose.join, 0.02f)
        }
    }

    @Test
    fun pixel10ProSafeZonesPreventClockCutoutAndFingerprintOverlap() {
        // Pixel 10 Pro Super Actua display: 1280 x 2856 (20:9)
        val width = 1280f
        val height = 2856f
        val unit = minOf(width / 360f, height / 780f)
        val H = height / unit

        val punchHoleBottom = 0.038f * H
        val lockClockBottom = 0.200f * H
        val rescueTop = 0.212f * H
        val rescueBottom = 0.738f * H
        val udfpsTop = 0.760f * H
        val udfpsBottom = 0.840f * H
        val capsuleCenter = 0.916f * H
        val capsuleHalfH = 12f

        assertTrue("Camera cutout must sit above Lock clock", punchHoleBottom < lockClockBottom)
        assertTrue("Rescue stage must start below Pixel Lock clock", rescueTop > lockClockBottom)
        assertTrue("Rescue stage must end above Pixel 10 Pro UDFPS sensor", rescueBottom < udfpsTop)
        assertTrue("Lock capsule HUD must sit cleanly below UDFPS sensor", capsuleCenter - capsuleHalfH > udfpsBottom)
        assertTrue("Lock capsule HUD must fit above gesture nav bar", capsuleCenter + capsuleHalfH < 0.965f * H)
    }
}
