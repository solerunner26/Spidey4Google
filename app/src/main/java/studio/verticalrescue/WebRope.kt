package studio.verticalrescue

import android.graphics.*
import kotlin.math.*

/**
 * Multi-fibre braided Spider-Man silk tether with loose specular fibrils, sticky attachment splat,
 * frayed crimson snap ends, traveling plasma beads, surge shock-rings, and delicate bi-chromatic
 * Charging AOD filament mode.
 */
internal class WebRope {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val n = 56
    private val px = FloatArray(n + 1)
    private val py = FloatArray(n + 1)
    private val nx = FloatArray(n + 1)
    private val ny = FloatArray(n + 1)

    class Look {
        var dark = true
        var aod = 0f          // 0 = full colour, 1 = Charging AOD filament
        var energy = 0f       // charging energy
        var surge = 0f        // plug-in surge boost
        var tint = Color.WHITE
        var glow = 0xff8be9ff.toInt()
    }

    private fun stroke(color: Int, alpha: Float, width: Float) {
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = color
        paint.alpha = (255f * alpha.coerceIn(0f, 1f)).roundToInt()
        paint.strokeWidth = width
    }

    /** Populates centreline coordinates + normals, and writes midpoint/pulse coords if needed. */
    private fun build(
        ax: Float, ay: Float, bx: Float, by: Float,
        bend: Float, vibration: Float, t: Float, upTo: Float
    ): Float {
        val dx = bx - ax
        val dy = by - ay
        val len = max(1f, hypot(dx, dy))
        val ux = -dy / len
        val uy = dx / len
        for (i in 0..n) {
            val s = i / n.toFloat() * upTo
            val sag = 4f * s * (1f - s) * bend + vibration * sin(PI.toFloat() * s * 3f) * sin(t * 38f)
            px[i] = ax + dx * s + ux * sag
            py[i] = ay + dy * s + uy * sag
        }
        for (i in 0..n) {
            val a = max(0, i - 1)
            val b = min(n, i + 1)
            val tx = px[b] - px[a]
            val ty = py[b] - py[a]
            val l = max(1e-3f, hypot(tx, ty))
            nx[i] = -ty / l
            ny[i] = tx / l
        }
        return len * upTo
    }

    private fun fibre(offset: (Int) -> Float) {
        path.reset()
        for (i in 0..n) {
            val o = offset(i)
            val x = px[i] + nx[i] * o
            val y = py[i] + ny[i] * o
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
    }

    fun cord(
        c: Canvas, ax: Float, ay: Float, bx: Float, by: Float,
        bend: Float, alpha: Float, look: Look, t: Float,
        seed: Int = 1, thickness: Float = 1.65f, upTo: Float = 1f, vibration: Float = 0f
    ) {
        if (alpha <= .004f || upTo <= .001f) return
        val length = build(ax, ay, bx, by, bend, vibration, t, upTo)
        val twist = max(1.5f, length / 8.2f)

        // Pure or blended Charging AOD filament: crisp low-pixel-count luminous silk
        if (look.aod > .01f) {
            val aodAlpha = alpha * look.aod
            fibre { 0f }
            if (look.energy > .05f) {
                stroke(0xff38bdf8.toInt(), aodAlpha * .22f * look.energy, 3.2f)
                c.drawPath(path, paint)
            }
            stroke(0xffe0f2fe.toInt(), aodAlpha * .82f, 0.95f)
            c.drawPath(path, paint)
            if (look.aod >= .99f) return
        }

        val fullAlpha = alpha * (1f - look.aod)
        val boost = (look.energy + look.surge * 1.4f).coerceAtMost(1.8f)

        // Underlay: neon bloom in dark mode, crisp aerial shadow + contrast edge in studio pearl light mode
        fibre { 0f }
        if (look.dark) {
            stroke(look.glow, fullAlpha * (.06f + .12f * boost), 10.5f + 3f * look.surge)
            c.drawPath(path, paint)
            stroke(look.glow, fullAlpha * (.13f + .24f * boost), 3.8f + 1.2f * look.surge)
            c.drawPath(path, paint)
        } else {
            c.save()
            c.translate(2.2f, 3.4f)
            stroke(0xff1e293b.toInt(), fullAlpha * .16f, 3.2f)
            c.drawPath(path, paint)
            c.restore()
            stroke(0xff64748b.toInt(), fullAlpha * .55f, thickness * 1.85f)
            c.drawPath(path, paint)
        }

        // Four braided helical silk strands
        val back = if (look.dark) 0xffa9b8cc.toInt() else 0xffcbd5e1.toInt()
        for (k in 0 until 4) {
            val phase = k * PI.toFloat() / 2f
            val front = k % 2 == 0
            fibre { i ->
                val s = i / n.toFloat()
                val taper = .55f + .45f * sin(PI.toFloat() * min(1f, s * 1.6f + .2f))
                thickness * .62f * taper * sin(2f * PI.toFloat() * s * twist + phase + seed)
            }
            stroke(if (front) look.tint else back, fullAlpha * (if (front) .96f else .70f), if (front) .64f else .50f)
            c.drawPath(path, paint)
        }
        fibre { 0f }
        stroke(look.tint, fullAlpha * .60f, thickness * .46f)
        c.drawPath(path, paint)

        // Loose gossamer fibrils catching neon light
        var r = seed * 1103515245 + 12345
        fun rnd(): Float {
            r = r * 1103515245 + 12345
            return ((r ushr 8) and 0xffff) / 65535f
        }
        val count = (length / 25f).toInt().coerceIn(1, 9)
        for (j in 0 until count) {
            val i = (n * (.12f + .76f * rnd())).toInt().coerceIn(1, n - 1)
            val side = if (rnd() > .5f) 1f else -1f
            val tx = px[i + 1] - px[i - 1]
            val ty = py[i + 1] - py[i - 1]
            val tl = max(1e-3f, hypot(tx, ty))
            val l = 2.5f + 4.5f * rnd()
            val ex = px[i] + (tx / tl) * l * .8f + nx[i] * side * l * .55f
            val ey = py[i] + (ty / tl) * l * .8f + ny[i] * side * l * .55f
            path.reset()
            path.moveTo(px[i], py[i])
            path.quadTo((px[i] + ex) / 2f + nx[i] * side * 1.2f, (py[i] + ey) / 2f + ny[i] * side * 1.2f, ex, ey)
            stroke(look.tint, fullAlpha * .55f, .38f)
            c.drawPath(path, paint)
        }

        if (upTo < 1f) splat(c, px[n], py[n], 6f + 3f * sin(t * 30f), t * 3f, fullAlpha, look, seed + 7, .55f)
    }

    /**
     * Draws traveling plasma energy beads along the last built cord and outputs the brightest bead's
     * scene position into [outLeadPos] so character 3D normal maps react to the moving light!
     */
    fun pulses(c: Canvas, alpha: Float, t: Float, look: Look, outLeadPos: FloatArray? = null) {
        if (alpha <= .01f) return
        val speed = .58f + look.surge * 1.15f
        val count = if (look.aod > .8f) 1 else 3
        var bestWeight = -1f
        for (k in 0 until count) {
            val u = ((t * speed + k / count.toFloat()) % 1f)
            val idx = (u * n).toInt().coerceIn(0, n)
            val fade = sin(PI.toFloat() * u)
            if (fade > bestWeight && outLeadPos != null) {
                bestWeight = fade
                outLeadPos[0] = px[idx]
                outLeadPos[1] = py[idx]
            }
            paint.style = Paint.Style.FILL
            paint.shader = null
            if (look.aod < .95f) {
                val glowAlpha = alpha * (1f - look.aod) * fade * (.32f + .28f * look.surge)
                paint.color = if (look.surge > .2f) 0xfff0abfc.toInt() else look.glow
                paint.alpha = (255f * glowAlpha.coerceIn(0f, 1f)).roundToInt()
                c.drawCircle(px[idx], py[idx], 4.8f + 3.2f * look.surge, paint)
            }
            paint.color = if (look.aod > .5f) 0xffbae6fd.toInt() else Color.WHITE
            paint.alpha = (255f * (alpha * fade * (.95f - .30f * look.aod)).coerceIn(0f, 1f)).roundToInt()
            c.drawCircle(px[idx], py[idx], if (look.aod > .5f) 1.3f else 1.55f + .6f * look.surge, paint)
        }
    }

    fun splat(
        c: Canvas, x: Float, y: Float, radius: Float, rotation: Float,
        alpha: Float, look: Look, seed: Int, grow: Float = 1f
    ) {
        if (alpha <= .004f || grow <= .001f) return
        val spokes = 9
        var r = seed * 214013 + 2531011
        fun rnd(): Float {
            r = r * 214013 + 2531011
            return ((r ushr 16) and 0x7fff) / 32767f
        }
        val ang = FloatArray(spokes)
        val len = FloatArray(spokes)
        for (i in 0 until spokes) {
            ang[i] = rotation + i * 2f * PI.toFloat() / spokes + (rnd() - .5f) * .45f
            len[i] = radius * grow * (.7f + .45f * rnd())
        }
        val line = if (look.aod > .5f) 0xffe0f2fe.toInt() else look.tint
        val w = if (look.aod > .5f) .75f else .56f
        if (!look.dark && look.aod < .5f) {
            path.reset()
            for (i in 0 until spokes) {
                path.moveTo(x, y)
                path.lineTo(x + cos(ang[i]) * len[i], y + sin(ang[i]) * len[i])
            }
            stroke(0xff475569.toInt(), alpha * .45f, 1.3f)
            c.drawPath(path, paint)
        }
        path.reset()
        for (i in 0 until spokes) {
            path.moveTo(x, y)
            path.lineTo(x + cos(ang[i]) * len[i], y + sin(ang[i]) * len[i])
        }
        for (ring in floatArrayOf(.42f, .78f)) {
            for (i in 0 until spokes) {
                val j = (i + 1) % spokes
                val x0 = x + cos(ang[i]) * len[i] * ring
                val y0 = y + sin(ang[i]) * len[i] * ring
                val x1 = x + cos(ang[j]) * len[j] * ring
                val y1 = y + sin(ang[j]) * len[j] * ring
                val mx = (x0 + x1) / 2f
                val my = (y0 + y1) / 2f
                path.moveTo(x0, y0)
                path.quadTo(x + (mx - x) * .78f, y + (my - y) * .78f, x1, y1)
            }
        }
        stroke(line, alpha * (.92f - .18f * look.aod), w)
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        paint.color = line
        paint.alpha = (255f * (alpha * (.90f - .20f * look.aod)).coerceIn(0f, 1f)).roundToInt()
        c.drawCircle(x, y, radius * .16f * grow, paint)
    }

    fun frayed(c: Canvas, ax: Float, ay: Float, ex: Float, ey: Float, alpha: Float, look: Look, t: Float, seed: Int) {
        if (alpha <= .004f) return
        val dx = ex - ax
        val dy = ey - ay
        val l = max(1f, hypot(dx, dy))
        val ux = -dy / l
        val uy = dx / l
        if (look.dark && look.aod < .7f) {
            path.reset()
            path.moveTo(ax, ay)
            path.lineTo(ex, ey)
            stroke(0xffff3759.toInt(), alpha * (1f - look.aod) * .25f, 6.2f)
            c.drawPath(path, paint)
        }
        for (k in 0 until 5) {
            val spread = (k - 2) * 2.6f + sin(t * 5f + k + seed) * 1.2f
            path.reset()
            path.moveTo(ax, ay)
            path.quadTo(
                ax + dx * .6f + ux * spread * .25f,
                ay + dy * .6f + uy * spread * .25f,
                ex + ux * spread,
                ey + uy * spread + abs(spread) * .4f
            )
            val color = when {
                look.aod > .5f -> 0xfffda4af.toInt()
                look.dark -> 0xffffd1d9.toInt()
                else -> 0xff9f1239.toInt()
            }
            stroke(color, alpha * (if (k == 2) .95f else .60f), if (k == 2) .72f else .46f)
            c.drawPath(path, paint)
        }
    }
}
