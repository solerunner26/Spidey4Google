package studio.verticalrescue

import android.graphics.*
import kotlin.math.*

/**
 * Spider-Man style web line: several silk fibres twisted into one cord, loose fibrils,
 * a glued "splat" where it lands, and frayed ends when it snaps. Drawn in scene units.
 */
internal class WebRope {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val n = 56
    private val px = FloatArray(n + 1)
    private val py = FloatArray(n + 1)
    private val nx = FloatArray(n + 1)
    private val ny = FloatArray(n + 1)

    class Look {
        var dark = true
        var outline = false
        var energy = 0f        // charging glow
        var tint = Color.WHITE // core tint
        var glow = 0xff7fe3ff.toInt()
    }

    private fun stroke(color: Int, alpha: Float, width: Float) {
        paint.shader = null; paint.style = Paint.Style.STROKE
        paint.color = color; paint.alpha = (255 * alpha.coerceIn(0f, 1f)).roundToInt(); paint.strokeWidth = width
    }

    /** Fills the centreline: quadratic bend plus an optional standing-wave vibration. */
    private fun build(ax: Float, ay: Float, bx: Float, by: Float, bend: Float, vibration: Float, t: Float, upTo: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val len = max(1f, hypot(dx, dy))
        val ux = -dy / len; val uy = dx / len
        for (i in 0..n) {
            val s = i / n.toFloat() * upTo
            val sag = 4 * s * (1 - s) * bend + vibration * sin(PI.toFloat() * s * 3) * sin(t * 38f)
            px[i] = ax + dx * s + ux * sag
            py[i] = ay + dy * s + uy * sag
        }
        for (i in 0..n) {
            val a = max(0, i - 1); val b = min(n, i + 1)
            val tx = px[b] - px[a]; val ty = py[b] - py[a]; val l = max(1e-3f, hypot(tx, ty))
            nx[i] = -ty / l; ny[i] = tx / l
        }
        return len * upTo
    }

    private fun fibre(offset: (Int) -> Float) {
        path.reset()
        for (i in 0..n) {
            val o = offset(i)
            val x = px[i] + nx[i] * o; val y = py[i] + ny[i] * o
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
    }

    /**
     * Draws a web cord from (ax,ay) to (bx,by). [upTo] < 1 draws a web still in flight.
     */
    fun cord(c: Canvas, ax: Float, ay: Float, bx: Float, by: Float, bend: Float, alpha: Float, look: Look,
             t: Float, seed: Int = 1, thickness: Float = 1.6f, upTo: Float = 1f, vibration: Float = 0f) {
        if (alpha <= .004f || upTo <= .001f) return
        val length = build(ax, ay, bx, by, bend, vibration, t, upTo)
        val twist = max(1.5f, length / 8.5f)
        if (look.outline) {
            fibre { 0f }; stroke(Color.WHITE, alpha * .85f, 1.0f); c.drawPath(path, paint)
            return
        }
        // Underlay: neon bloom in the dark, a soft contact shadow + contrast edge in the light.
        fibre { 0f }
        if (look.dark) {
            stroke(look.glow, alpha * (.05f + .10f * look.energy), 9f); c.drawPath(path, paint)
            stroke(look.glow, alpha * (.10f + .22f * look.energy), 3.6f); c.drawPath(path, paint)
        } else {
            c.save(); c.translate(2.2f, 3.4f)
            stroke(0xff1e293b.toInt(), alpha * .16f, 3.2f); c.drawPath(path, paint); c.restore()
            stroke(0xff64748b.toInt(), alpha * .55f, thickness * 1.9f); c.drawPath(path, paint)
        }
        // Twisted silk: four fibres phase-shifted around the cord, back fibres dimmer.
        val back = if (look.dark) 0xffa9b8cc.toInt() else 0xffcbd5e1.toInt()
        for (k in 0 until 4) {
            val phase = k * PI.toFloat() / 2
            val front = k % 2 == 0
            fibre { i ->
                val s = i / n.toFloat()
                val taper = .55f + .45f * sin(PI.toFloat() * min(1f, s * 1.6f + .2f))
                thickness * .62f * taper * sin(2 * PI.toFloat() * s * twist + phase + seed)
            }
            stroke(if (front) look.tint else back, alpha * (if (front) .95f else .7f), if (front) .62f else .5f)
            c.drawPath(path, paint)
        }
        fibre { 0f }; stroke(look.tint, alpha * .55f, thickness * .45f); c.drawPath(path, paint)
        // Loose fibrils that catch the light.
        var r = seed * 1103515245 + 12345
        fun rnd(): Float { r = r * 1103515245 + 12345; return ((r ushr 8) and 0xffff) / 65535f }
        val count = (length / 26f).toInt().coerceIn(1, 9)
        for (j in 0 until count) {
            val i = (n * (.12f + .76f * rnd())).toInt().coerceIn(1, n - 1)
            val side = if (rnd() > .5f) 1f else -1f
            val tx = px[i + 1] - px[i - 1]; val ty = py[i + 1] - py[i - 1]; val tl = max(1e-3f, hypot(tx, ty))
            val l = 2.5f + 4.5f * rnd()
            val ex = px[i] + (tx / tl) * l * .8f + nx[i] * side * l * .55f
            val ey = py[i] + (ty / tl) * l * .8f + ny[i] * side * l * .55f
            path.reset(); path.moveTo(px[i], py[i])
            path.quadTo((px[i] + ex) / 2 + nx[i] * side * 1.2f, (py[i] + ey) / 2 + ny[i] * side * 1.2f, ex, ey)
            stroke(look.tint, alpha * .55f, .38f); c.drawPath(path, paint)
        }
        // In-flight tip: a small spreading web ball.
        if (upTo < 1f) splat(c, px[n], py[n], 6f + 3f * sin(t * 30f), t * 3f, alpha, look, seed + 7, .55f)
    }

    /** Energy beads travelling along the last built cord. */
    fun pulses(c: Canvas, alpha: Float, t: Float, look: Look) {
        if (alpha <= .01f || look.outline) return
        for (k in 0 until 3) {
            val u = ((t * .55f + k / 3f) % 1f)
            val i = (u * n).toInt().coerceIn(0, n)
            val fade = sin(PI.toFloat() * u)
            paint.style = Paint.Style.FILL; paint.shader = null
            paint.color = look.glow; paint.alpha = (255 * alpha * fade * .28f).roundToInt(); c.drawCircle(px[i], py[i], 4.2f, paint)
            paint.color = Color.WHITE; paint.alpha = (255 * alpha * fade * .95f).roundToInt(); c.drawCircle(px[i], py[i], 1.4f, paint)
        }
    }

    /** A web splat glued at (x,y): irregular spokes, two sagging rings and a central wad. */
    fun splat(c: Canvas, x: Float, y: Float, radius: Float, rotation: Float, alpha: Float, look: Look, seed: Int, grow: Float = 1f) {
        if (alpha <= .004f || grow <= .001f) return
        val spokes = 9
        var r = seed * 214013 + 2531011
        fun rnd(): Float { r = r * 214013 + 2531011; return ((r ushr 16) and 0x7fff) / 32767f }
        val ang = FloatArray(spokes); val len = FloatArray(spokes)
        for (i in 0 until spokes) {
            ang[i] = rotation + i * 2 * PI.toFloat() / spokes + (rnd() - .5f) * .45f
            len[i] = radius * grow * (.7f + .45f * rnd())
        }
        val line = if (look.outline) Color.WHITE else look.tint
        val w = if (look.outline) .8f else .55f
        if (!look.dark && !look.outline) {
            path.reset()
            for (i in 0 until spokes) { path.moveTo(x, y); path.lineTo(x + cos(ang[i]) * len[i], y + sin(ang[i]) * len[i]) }
            stroke(0xff475569.toInt(), alpha * .45f, 1.3f); c.drawPath(path, paint)
        }
        path.reset()
        for (i in 0 until spokes) { path.moveTo(x, y); path.lineTo(x + cos(ang[i]) * len[i], y + sin(ang[i]) * len[i]) }
        for (ring in floatArrayOf(.42f, .78f)) {
            for (i in 0 until spokes) {
                val j = (i + 1) % spokes
                val x0 = x + cos(ang[i]) * len[i] * ring; val y0 = y + sin(ang[i]) * len[i] * ring
                val x1 = x + cos(ang[j]) * len[j] * ring; val y1 = y + sin(ang[j]) * len[j] * ring
                val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2
                path.moveTo(x0, y0); path.quadTo(x + (mx - x) * .78f, y + (my - y) * .78f, x1, y1)
            }
        }
        stroke(line, alpha * .92f, w); c.drawPath(path, paint)
        paint.style = Paint.Style.FILL; paint.color = line; paint.alpha = (255 * alpha * .9f).roundToInt()
        c.drawCircle(x, y, radius * .16f * grow, paint)
    }

    /** A snapped line: fibres unravel and fan out at the free end. */
    fun frayed(c: Canvas, ax: Float, ay: Float, ex: Float, ey: Float, alpha: Float, look: Look, t: Float, seed: Int) {
        if (alpha <= .004f) return
        val dx = ex - ax; val dy = ey - ay; val l = max(1f, hypot(dx, dy))
        val ux = -dy / l; val uy = dx / l
        if (look.dark && !look.outline) {
            path.reset(); path.moveTo(ax, ay); path.lineTo(ex, ey)
            stroke(0xffff3759.toInt(), alpha * .22f, 6f); c.drawPath(path, paint)
        }
        for (k in 0 until 5) {
            val spread = (k - 2) * 2.6f + sin(t * 5f + k + seed) * 1.2f
            path.reset(); path.moveTo(ax, ay)
            path.quadTo(ax + dx * .6f + ux * spread * .25f, ay + dy * .6f + uy * spread * .25f,
                ex + ux * spread, ey + uy * spread + abs(spread) * .4f)
            val color = if (look.outline) Color.WHITE else if (look.dark) 0xffffd1d9.toInt() else 0xff9f1239.toInt()
            stroke(color, alpha * (if (k == 2) .95f else .6f), if (k == 2) .7f else .45f)
            c.drawPath(path, paint)
        }
    }
}
