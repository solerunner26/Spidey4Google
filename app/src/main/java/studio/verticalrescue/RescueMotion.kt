package studio.verticalrescue

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

internal enum class Rescue(val durationMs: Long) {
    /** Waking to Lock Screen / starting Screen Saver: MJ slips, Spider-Sense fires, Spidey dives & catches her. */
    CATCH(2650L),
    /** Unlocking to Home Screen: cord snaps, Spidey coils and shoots a high-velocity braided silk line. */
    WEB(2900L),
    /** Plugging into USB-C / Qi2 Wireless / Pixel Stand: arc-flash at wrist + plasma surge reeling MJ closer. */
    SURGE(2250L),
}

/**
 * Per-surface rescue timeline. Holds pending triggers briefly so transitions that fire a few
 * milliseconds before a surface becomes visible still play cleanly from frame 0.
 */
internal class RescueMotion {
    private var pending: Rescue? = null
    private var pendingAt = 0L
    private var running: Rescue? = null
    private var startedAt = 0L

    @Synchronized
    fun trigger(kind: Rescue, now: Long) {
        if (running == kind && now - startedAt < 1200L) return
        if (pending == kind && now - pendingAt < 1200L) return
        pending = kind
        pendingAt = now
    }

    @Synchronized
    fun reset() {
        pending = null
        running = null
    }

    val busy: Boolean
        @Synchronized get() = pending != null || running != null

    @Synchronized
    fun sample(now: Long, out: Effect): Effect {
        pending?.let {
            if (now - pendingAt < 2600L) {
                running = it
                startedAt = now
            }
            pending = null
        }
        val kind = running
        if (kind == null) {
            out.kind = null
            out.progress = 0f
            return out
        }
        val p = (now - startedAt).toFloat() / kind.durationMs
        if (p >= 1f) {
            running = null
            out.kind = null
            out.progress = 0f
            return out
        }
        out.kind = kind
        out.progress = p.coerceAtLeast(0f)
        return out
    }

    class Effect {
        var kind: Rescue? = null
        var progress = 0f
    }
}

/** Evaluated choreography pose for a single frame. Distances are fractions of normalized scene height. */
internal class Pose {
    var fall = 0f
    var join = 0f
    var dive = 0f
    var heroDy = 0f
    var heroRot = 0f
    var mjRot = 0f
    var webHide = 0f
    var snap = 0f
    var shot = -1f
    var shotAlpha = 0f
    var splat = 0f
    var vibration = 0f
    var flash = -1f
    var streak = 0f
    var ghost = 0f
    var sense = 0f
    var surge = 0f

    fun clear(): Pose {
        fall = 0f; join = 0f; dive = 0f; heroDy = 0f; heroRot = 0f; mjRot = 0f
        webHide = 0f; snap = 0f; shot = -1f; shotAlpha = 0f; splat = 0f; vibration = 0f
        flash = -1f; streak = 0f; ghost = 0f; sense = 0f; surge = 0f
        return this
    }

    fun set(kind: Rescue?, p: Float): Pose {
        clear()
        when (kind) {
            Rescue.CATCH -> {
                sense = bump(p, 0f, .30f)
                fall = .155f * outCubic(c01(p / .32f)) * (1f - smooth(c01((p - .48f) / .16f)))
                mjRot = 13.5f * outCubic(c01(p / .32f)) * (1f - smooth(c01((p - .44f) / .40f)))
                dive = strongEaseOut(c01((p - .12f) / .31f)) * (1f - inOutCubic(c01((p - .58f) / .32f)))
                join = if (p >= .43f) 1f - smooth(c01((p - .83f) / .17f)) else 0f
                heroRot = 9.5f * bump(p, .11f, .62f)
                ghost = bump(p, .11f, .50f)
                streak = bump(p, 0f, .70f)
                webHide = smooth(c01(p / .07f)) * (1f - smooth(c01((p - .79f) / .16f)))
                if (p in .43f..0.72f) flash = (p - .43f) / .29f
            }
            Rescue.WEB -> {
                snap = bump(p, 0f, .24f)
                webHide = smooth(c01(p / .05f)) * (1f - smooth(c01((p - .82f) / .13f)))
                fall = .21f * outCubic(c01(p / .30f)) * (1f - smooth(c01((p - .61f) / .13f)))
                mjRot = 15f * outCubic(c01(p / .30f)) * (1f - smooth(c01((p - .42f) / .33f)))
                if (p >= .16f) {
                    shot = strongEaseOut(c01((p - .16f) / .18f))
                    shotAlpha = 1f - smooth(c01((p - .82f) / .11f))
                }
                splat = outBack(c01((p - .34f) / .08f))
                join = (outBack(c01((p - .39f) / .19f)) * (1f - inOutCubic(c01((p - .74f) / .24f)))).coerceAtMost(1.06f)
                heroRot = -6.5f * bump(p, .14f, .33f) + 5.2f * bump(p, .39f, .64f)
                heroDy = -.015f * bump(p, .14f, .33f)
                vibration = if (p > .34f) 7.5f * exp(-(p - .34f) * 21f) else 0f
                streak = bump(p, 0f, .62f)
                if (p in .54f..0.80f) flash = (p - .54f) / .26f
            }
            Rescue.SURGE -> {
                // Charger connected: vibrant plasma surge travels down the web and reels MJ in with spring bounce
                surge = bump(p, 0f, .95f)
                vibration = 5.8f * exp(-p * 6.5f)
                join = 0.42f * outBack(c01((p - .12f) / .28f)) * (1f - inOutCubic(c01((p - .62f) / .36f)))
                heroDy = -.009f * bump(p, 0f, .40f)
                heroRot = 3.5f * bump(p, .08f, .52f)
                mjRot = -4.2f * bump(p, .14f, .65f)
                if (p in .06f..0.46f) flash = (p - .06f) / .40f
                streak = 0.45f * bump(p, .05f, .65f)
            }
            null -> {}
        }
        return this
    }

    companion object {
        fun c01(x: Float) = x.coerceIn(0f, 1f)
        fun smooth(x: Float) = x * x * (3f - 2f * x)
        fun bump(p: Float, a: Float, b: Float) = sin(PI.toFloat() * c01((p - a) / (b - a))).coerceIn(0f, 1f)
        fun outCubic(x: Float) = 1f - (1f - x) * (1f - x) * (1f - x)
        /** Strong responsive ease-out curve inspired by cubic-bezier(0.23, 1, 0.32, 1). */
        fun strongEaseOut(x: Float): Float {
            val inv = 1f - x
            return 1f - inv * inv * inv * inv
        }
        fun inOutCubic(x: Float) = if (x < .5f) 4f * x * x * x else 1f - 4f * (1f - x) * (1f - x) * (1f - x)
        fun outBack(x: Float): Float {
            val s = 1.65f
            val y = x - 1f
            return 1f + y * y * ((s + 1f) * y + s)
        }
    }
}
