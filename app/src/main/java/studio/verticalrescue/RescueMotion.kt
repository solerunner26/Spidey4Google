package studio.verticalrescue

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

internal enum class Rescue(val durationMs: Long) {
    /** Waking to the lock screen: MJ slips, Spider-Man dives down and catches her hand. */
    CATCH(2600L),
    /** Unlocking: the old line snaps, Spider-Man fires a fresh web and yanks MJ up to him. */
    WEB(2900L),
}

/**
 * A shared rescue timeline. Triggers are held until the first visible frame so the
 * animation is never consumed while the wallpaper is hidden, and dropped if that frame
 * never comes (for example, unlocking straight into another app).
 */
internal class RescueMotion {
    private var pending: Rescue? = null
    private var pendingAt = 0L
    private var running: Rescue? = null
    private var startedAt = 0L

    @Synchronized fun trigger(kind: Rescue, now: Long) {
        // Pixel reports some transitions twice (command + broadcast); keep the first.
        if (running == kind && now - startedAt < 1500L) return
        if (pending == kind && now - pendingAt < 1500L) return
        pending = kind
        pendingAt = now
    }

    @Synchronized fun reset() {
        pending = null
        running = null
    }

    val busy: Boolean @Synchronized get() = pending != null || running != null

    /** Called once per drawn frame. Returns the active effect and its 0..1 progress. */
    @Synchronized fun sample(now: Long, out: Effect): Effect {
        pending?.let {
            if (now - pendingAt < 2500L) { running = it; startedAt = now }
            pending = null
        }
        val kind = running
        if (kind == null) { out.kind = null; out.progress = 0f; return out }
        val p = (now - startedAt).toFloat() / kind.durationMs
        if (p >= 1f) { running = null; out.kind = null; out.progress = 0f; return out }
        out.kind = kind
        out.progress = p.coerceAtLeast(0f)
        return out
    }

    class Effect { var kind: Rescue? = null; var progress = 0f }
}

/** Choreography for one moment of a rescue. All distances are fractions of the scene height. */
internal class Pose {
    var fall = 0f; var join = 0f; var dive = 0f
    var heroDy = 0f; var heroRot = 0f; var mjRot = 0f
    var webHide = 0f; var snap = 0f
    var shot = -1f; var shotAlpha = 0f; var splat = 0f; var vibration = 0f
    var flash = -1f; var streak = 0f; var ghost = 0f; var sense = 0f

    fun clear(): Pose {
        fall = 0f; join = 0f; dive = 0f; heroDy = 0f; heroRot = 0f; mjRot = 0f
        webHide = 0f; snap = 0f; shot = -1f; shotAlpha = 0f; splat = 0f; vibration = 0f
        flash = -1f; streak = 0f; ghost = 0f; sense = 0f
        return this
    }

    fun set(kind: Rescue?, p: Float): Pose {
        clear()
        when (kind) {
            Rescue.CATCH -> {
                sense = bump(p, 0f, .32f)
                fall = .15f * outCubic(c01(p / .32f)) * (1 - smooth(c01((p - .5f) / .15f)))
                mjRot = 13f * outCubic(c01(p / .32f)) * (1 - smooth(c01((p - .45f) / .4f)))
                dive = inOutQuad(c01((p - .14f) / .30f)) * (1 - inOutCubic(c01((p - .58f) / .30f)))
                join = if (p >= .44f) 1 - smooth(c01((p - .84f) / .16f)) else 0f
                heroRot = 9f * bump(p, .12f, .62f)
                ghost = bump(p, .12f, .50f)
                streak = bump(p, 0f, .72f)
                webHide = smooth(c01(p / .08f)) * (1 - smooth(c01((p - .80f) / .15f)))
                if (p in .44f..0.72f) flash = (p - .44f) / .28f
            }
            Rescue.WEB -> {
                snap = bump(p, 0f, .24f)
                webHide = smooth(c01(p / .05f)) * (1 - smooth(c01((p - .82f) / .12f)))
                fall = .21f * outCubic(c01(p / .30f)) * (1 - smooth(c01((p - .62f) / .12f)))
                mjRot = 15f * outCubic(c01(p / .30f)) * (1 - smooth(c01((p - .42f) / .32f)))
                if (p >= .17f) {
                    shot = outQuad(c01((p - .17f) / .18f))
                    shotAlpha = 1 - smooth(c01((p - .82f) / .10f))
                }
                splat = outBack(c01((p - .35f) / .08f))
                join = (outBack(c01((p - .40f) / .18f)) * (1 - inOutCubic(c01((p - .74f) / .24f)))).coerceAtMost(1.06f)
                heroRot = -6f * bump(p, .15f, .33f) + 5f * bump(p, .40f, .64f)
                heroDy = -.014f * bump(p, .15f, .33f)
                vibration = if (p > .35f) 7f * exp(-(p - .35f) * 22f) else 0f
                streak = bump(p, 0f, .62f)
                if (p in .55f..0.80f) flash = (p - .55f) / .25f
            }
            null -> {}
        }
        return this
    }

    companion object {
        fun c01(x: Float) = x.coerceIn(0f, 1f)
        fun smooth(x: Float) = x * x * (3 - 2 * x)
        fun bump(p: Float, a: Float, b: Float) = sin(PI.toFloat() * c01((p - a) / (b - a)))
        fun outCubic(x: Float) = 1 - (1 - x) * (1 - x) * (1 - x)
        fun outQuad(x: Float) = 1 - (1 - x) * (1 - x)
        fun inOutQuad(x: Float) = if (x < .5f) 2 * x * x else 1 - 2 * (1 - x) * (1 - x)
        fun inOutCubic(x: Float) = if (x < .5f) 4 * x * x * x else 1 - 4 * (1 - x) * (1 - x) * (1 - x)
        fun outBack(x: Float): Float { val s = 1.7f; val y = x - 1; return 1 + y * y * ((s + 1) * y + s) }
    }
}
