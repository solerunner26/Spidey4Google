package studio.verticalrescue

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import kotlin.math.*

data class RescueState(val level: Int, val charging: Boolean, val dark: Boolean) {
    val status: String get() = if (charging) when (level) {
        in 0..39 -> "WEB LOCKED"
        in 40..79 -> "THWIP! HANG ON"
        in 80..98 -> "REELING IN"
        else -> "GOTCHA, TIGER"
    } else when (level) {
        in 0..15 -> "WEB SNAPPED!"
        in 16..49 -> "LOSING TENSION"
        else -> "SWINGING FREE"
    }
}

/** Where battery text may appear. Home screens never get text: app icons live there. */
internal enum class Hud { NONE, LOCK, FULL }

/** Decoded once per process and shared by every engine, dream and preview. */
internal object Art {
    class Sheet(val tex: Int, val line: Int, val shadow: Int, val shadowPad: Float, val handX: Float, val handY: Float)
    val hero = Sheet(R.drawable.hero_tex, R.drawable.hero_line, R.drawable.hero_shadow, .0788f, .510f, .970f)
    val mj = Sheet(R.drawable.mj_tex, R.drawable.mj_line, R.drawable.mj_shadow2, .0784f, .714f, .009f)
    private val cache = HashMap<Int, Bitmap>()
    @Synchronized fun get(context: Context, id: Int): Bitmap = cache.getOrPut(id) {
        BitmapFactory.decodeResource(context.resources, id, BitmapFactory.Options().apply { inScaled = false })
    }
}

/**
 * 2.5D aerial rescue. The scene is laid out in units of a 360-wide design space; every
 * character texture is pre-scaled to its on-screen pixel size for crisp, alias-free detail.
 */
internal class SpideyNeonRenderer(private val context: Context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val matrix = Matrix()
    private val web = WebRope()
    private val look = WebRope.Look()
    private val thin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    /** One on-screen character: shared source art plus this renderer's scaled copies. */
    private inner class Figure(val sheet: Art.Sheet) {
        val material = SuitMaterial()
        val src: Bitmap get() = Art.get(context, sheet.tex)
        val aspect = src.width / src.height.toFloat()
        private var scaled: Bitmap? = null
        private var line: Bitmap? = null
        private var lineH = 0
        val shadow: Bitmap by lazy { Art.get(context, sheet.shadow) }
        fun texture(px: Float): Bitmap = scaled.fit(src, px).also { scaled = it }
        fun lineArt(px: Float): Bitmap {
            val cur = line
            if (cur != null && abs(px - lineH) / lineH < .12f) return cur
            val made = downscale(Art.get(context, sheet.line), px.roundToInt())
            line = made; lineH = made.height
            return made
        }
    }

    private fun Bitmap?.fit(src: Bitmap, px: Float): Bitmap {
        if (this != null && abs(px - height) / height < .12f) return this
        return downscale(src, px.roundToInt())
    }

    /** Progressive 2x box reduction, then one bilinear step: no shimmer or aliasing. */
    private fun downscale(src: Bitmap, targetH: Int): Bitmap {
        val h = targetH.coerceIn(16, src.height)
        var b = src
        while (b.height >= h * 2) {
            val next = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            if (b !== src) b.recycle()
            b = next
        }
        if (b.height != h) {
            val next = Bitmap.createScaledBitmap(b, max(1, (b.width * h / b.height.toFloat()).roundToInt()), h, true)
            if (b !== src) b.recycle()
            b = next
        }
        return if (b === src) src.copy(Bitmap.Config.ARGB_8888, false) else b
    }

    private val hero = Figure(Art.hero)
    private val mj = Figure(Art.mj)

    private fun halo(color: Int) = RadialGradient(0f, 0f, 1f,
        intArrayOf(color, color and 0xffffff or 0x50000000, color and 0xffffff or 0x14000000, color and 0xffffff),
        floatArrayOf(0f, .35f, .7f, 1f), Shader.TileMode.CLAMP)
    private val red = halo(0xffff1744.toInt())
    private val blue = halo(0xff00b0ff.toInt())
    private val violet = halo(0xffd946ef.toInt())
    private val white = halo(Color.WHITE)
    private val metal = LinearGradient(-1f, 0f, 1f, 0f,
        intArrayOf(0xffe85c76.toInt(), 0xffebd7dc.toInt(), Color.WHITE, 0xffc8ecff.toInt(), 0xff619fee.toInt()),
        null, Shader.TileMode.MIRROR)

    private var last = 0L
    private var wasOutline = false
    private var level = -1f
    private var night = 1f
    private var power = 1f
    private var broken = 0f
    private var regTop = -1f
    private var regBot = -1f
    private var webCache: Path? = null
    private var webKey = 0L
    private val start = SystemClock.uptimeMillis()
    private val pose = Pose()
    private val ghostPose = Pose()

    private fun mix(a: Int, b: Int, t: Float) = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt())

    private fun ink(color: Int, alpha: Float = 1f) {
        paint.shader = null; paint.xfermode = null; paint.colorFilter = null; paint.style = Paint.Style.FILL
        paint.color = color; paint.alpha = (255 * alpha.coerceIn(0f, 1f)).roundToInt()
    }

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, shader: Shader, strength: Float, stretch: Float = 1.15f) {
        if (strength <= .003f) return
        ink(Color.WHITE, strength); c.save(); c.translate(x, y); c.scale(r, r * stretch)
        paint.shader = shader; c.drawCircle(0f, 0f, 1f, paint); c.restore(); paint.shader = null
    }

    /** Maps a point in a figure's normalised texture space to scene space. */
    private fun anchor(out: FloatArray, f: Figure, x: Float, y: Float, h: Float, angle: Float, u: Float, v: Float) {
        val w = h * f.aspect
        val lx = (u - f.sheet.handX) * w; val ly = (v - f.sheet.handY) * h
        val a = Math.toRadians(angle.toDouble()); val cs = cos(a).toFloat(); val sn = sin(a).toFloat()
        out[0] = x + lx * cs - ly * sn; out[1] = y + lx * sn + ly * cs
    }

    private class Light(val d1x: Float, val d1y: Float, val c1: Int, val d2x: Float, val d2y: Float, val c2: Int)
    private val heroLight = Light(-1.6f, -2.6f, 0xffff5470.toInt(), .6f, 2.8f, 0xffe879f9.toInt())
    private val mjLight = Light(1.8f, 2.4f, 0xff52d6ff.toInt(), -.4f, -2.8f, 0xffe879f9.toInt())

    private fun figure(c: Canvas, f: Figure, x: Float, y: Float, h: Float, angle: Float, t: Float, unit: Float,
                       outline: Boolean, alpha: Float, lit: Light, fusion: Float, shadow: Boolean) {
        val w = h * f.aspect
        val l = -w * f.sheet.handX; val top = -h * f.sheet.handY
        c.save(); c.translate(x, y); c.rotate(angle)
        if (outline) {
            val art = f.lineArt(h * unit)
            ink(Color.WHITE, alpha); rect.set(l, top, l + w, top + h)
            c.drawBitmap(art, null, rect, paint)
            c.restore(); return
        }
        if (shadow) {
            val pad = h * f.sheet.shadowPad
            val ox = w * .10f + 8f; val oy = h * .05f + 6f
            ink(Color.WHITE, alpha * (.20f + .14f * (1 - night)))
            rect.set(l - pad + ox, top - pad + oy, l + w + pad + ox, top + h + pad + oy)
            c.drawBitmap(f.shadow, null, rect, paint)
        }
        val tex = f.texture(h * unit)
        ink(Color.WHITE, alpha)
        if (c.isHardwareAccelerated) {
            val texel = tex.height / (h * unit) // texture pixels per device pixel
            val k = texel * unit * .55f
            val phase = (t % 8.5f) / 8.5f
            val sweepOn = phase < .32f
            f.material.bind(tex)
            f.material.light(
                lit.d1x * k, lit.d1y * k, lit.c1, .30f + .45f * night,
                lit.d2x * k, lit.d2y * k, lit.c2, fusion * (.25f + .35f * night),
                if (sweepOn) -0.4f + phase / .32f * 1.9f else -9f, if (sweepOn) .16f + .10f * (1 - night) else 0f,
                .18f)
            c.save(); c.translate(l, top); c.scale(w / tex.width, h / tex.height)
            paint.shader = f.material.shader
            c.drawRect(0f, 0f, tex.width.toFloat(), tex.height.toFloat(), paint)
            paint.shader = null; c.restore()
        } else {
            rect.set(l, top, l + w, top + h); c.drawBitmap(tex, null, rect, paint)
        }
        c.restore()
    }

    /** A giant orb web stretching in from the top-left corner: Spider-Man's signature backdrop. */
    private fun backdropWeb(c: Canvas, W: Float, H: Float, t: Float, outline: Boolean) {
        val key = (W.roundToInt().toLong() shl 20) or H.roundToInt().toLong()
        val p = webCache.takeIf { webKey == key } ?: Path().also { wp ->
            val ox = -W / 2 - 24f; val oy = -30f
            val spokes = 11
            val angles = FloatArray(spokes) { i -> (6f + i * 84f / (spokes - 1)) * PI.toFloat() / 180f + (if (i % 2 == 0) .015f else -.02f) }
            val reach = hypot(W, H) * 1.15f
            for (a in angles) { wp.moveTo(ox, oy); wp.lineTo(ox + cos(a) * reach, oy + sin(a) * reach) }
            var r = 34f; var ring = 0
            while (r < reach) {
                for (i in 0 until spokes - 1) {
                    val a0 = angles[i]; val a1 = angles[i + 1]; val am = (a0 + a1) / 2
                    val wob = 1f + .03f * sin(ring * 1.7f + i * 2.3f)
                    wp.moveTo(ox + cos(a0) * r * wob, oy + sin(a0) * r * wob)
                    wp.quadTo(ox + cos(am) * r * .9f, oy + sin(am) * r * .9f, ox + cos(a1) * r, oy + sin(a1) * r)
                }
                r *= 1.27f; r += 8f; ring++
            }
            webCache = wp; webKey = key
        }
        val ox = -W / 2 - 24f; val oy = -30f
        val base = if (outline) Color.WHITE else mix(0xff64748b.toInt(), 0xffd6e4ff.toInt(), night)
        val strength = if (outline) .10f else .05f + .03f * (1 - night)
        paint.reset(); paint.isAntiAlias = true; paint.style = Paint.Style.STROKE; paint.strokeWidth = .7f
        paint.shader = RadialGradient(ox, oy, hypot(W, H) * .95f,
            intArrayOf(base, base and 0xffffff or 0x66000000, base and 0xffffff), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        paint.alpha = (255 * strength).roundToInt()
        c.drawPath(p, paint)
        paint.shader = null; paint.style = Paint.Style.FILL
        paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG
    }

    /** Up-drafting motes; during a rescue they stretch into falling-speed streaks. */
    private fun motes(c: Canvas, W: Float, H: Float, t: Float, streak: Float) {
        val color = mix(0xff94a3b8.toInt(), 0xffcfe0ff.toInt(), night)
        for (i in 0 until 34) {
            val sx = ((i * 0.61803f) % 1f) - .5f
            val speed = 18f + (i * 37 % 23) + streak * 420f
            val y = H - ((i * 97.3f + t * speed) % (H + 140f)) + 70f
            val x = sx * W * 1.05f
            val size = .5f + (i * 13 % 7) / 9f
            val a = (.10f + .14f * night) * (.4f + .6f * ((i * 29 % 11) / 10f))
            if (streak > .02f) {
                paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = size * .8f; paint.shader = null; paint.color = color
                paint.alpha = (255 * min(1f, a + streak * .35f)).roundToInt()
                c.drawLine(x, y, x, y + 4f + streak * (60f + (i * 17 % 70)), paint)
                paint.style = Paint.Style.FILL
            } else {
                ink(color, a); c.drawCircle(x, y, size, paint)
            }
        }
    }

    private val pa = FloatArray(2)
    private val pb = FloatArray(2)
    private val pTop = FloatArray(2)
    private val pHead = FloatArray(2)

    /**
     * @param rescue current lock/unlock rescue, or null when idle.
     * @param outline Always-on style: white line art on pure black.
     */
    fun draw(c: Canvas, state: RescueState, width: Int = c.width, height: Int = c.height, hud: Hud = Hud.FULL,
             rescue: Rescue? = null, progress: Float = 0f, outline: Boolean = false, drift: Float = 0f) {
        if (width <= 0 || height <= 0) return
        val now = SystemClock.uptimeMillis()
        // Snap (no easing) on the first frame and whenever the always-on mode toggles.
        val k = if (last == 0L || outline != wasOutline) 1f else 1f - exp(-((now - last).coerceIn(0, 100)).toFloat() / 230f)
        last = now; wasOutline = outline
        val t = ((now - start) % 3600000L) / 1000f
        if (level < 0) level = state.level.toFloat()
        level += (state.level - level) * k
        night += ((if (state.dark || outline) 1f else 0f) - night) * k
        power += ((if (state.charging) 1f else 0f) - power) * k
        broken += ((if (!state.charging && state.level <= 15) 1f else 0f) - broken) * k

        // Background: deep space-black or studio pearl, with a soft vignette.
        if (outline) c.drawColor(Color.BLACK) else {
            val center = mix(0xffffffff.toInt(), 0xff0b0d18.toInt(), night)
            val edge = mix(0xffe6ebf2.toInt(), 0xff010103.toInt(), night)
            paint.reset(); paint.isDither = true
            paint.shader = RadialGradient(width / 2f, height * .46f, hypot(width.toFloat(), height.toFloat()) * .62f,
                intArrayOf(center, edge), null, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null; paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG
        }

        val unit = min(width / 360f, height / 760f)
        val W = width / unit; val H = height / unit
        c.save(); c.translate(width / 2f, 0f); c.scale(unit, unit)
        // OLED care: slow micro-drift (and a larger orbit for always-on).
        c.translate(1.8f * sin(t * .11f) + drift * 6f, 2.1f * sin(t * .087f) + drift * 4f)

        backdropWeb(c, W, H, t, outline)
        if (!outline) {
            pose.set(rescue, progress)
            motes(c, W, H, t, pose.streak)
        } else pose.clear()

        // Layout: characters fill a band that never collides with this surface's text.
        val (bandTop, bandBot) = when {
            outline -> .14f to .80f
            hud == Hud.FULL -> .05f to .79f
            hud == Hud.LOCK -> .10f to .74f
            else -> .08f to .93f
        }
        if (regTop < 0) { regTop = bandTop; regBot = bandBot }
        regTop += (bandTop - regTop) * k; regBot += (bandBot - regBot) * k
        val top = regTop * H; val bottom = regBot * H

        val p = level / 100f
        val ease = p * p * (3 - 2 * p)
        val h0 = min(H, 860f)
        val shrink = 1f - .08f * (1 - ease)           // drifting apart also recedes into depth
        var heroH = .33f * h0 * shrink
        var mjH = .262f * h0 * shrink
        var gap = h0 * (.006f + .27f * (1 - ease))
        val extent = heroH * .97f + gap + mjH * .99f
        val fit = min(1f, (bottom - top) / extent)
        heroH *= fit; mjH *= fit; gap *= fit
        val wind = sin(t * .91f) * (2.4f - power * 1.6f)
        val breathe = sin(t * 1.3f) * 1.4f
        val ay0 = (top + bottom) / 2 - (heroH * .97f + gap + mjH * .99f) / 2 + heroH * .97f + breathe
        val by0 = ay0 + gap
        val ax0 = 10f + (-15f * (1 - ease) + wind)
        val bx0 = 10f + (13f * (1 - ease) - wind * .62f)
        val clasp = h0 * .006f

        fun resolve(q: Pose, out: FloatArray) {
            val mjFree = by0 + q.fall * h0
            val hy = ay0 + q.heroDy * h0 + q.dive * (mjFree - clasp - ay0)
            val hx = ax0 + q.dive * (bx0 - 3f - ax0)
            out[0] = hx; out[1] = hy
        }
        resolve(pose, pa)
        val ax = pa[0]; val ay = pa[1]
        val mjFree = by0 + pose.fall * h0
        val bx = bx0 + (ax + 3f - bx0) * pose.join
        val by = mjFree + (ay + clasp - mjFree) * pose.join
        val heroAngle = -3f + wind * .57f + pose.heroRot
        val mjAngle = 2.6f - wind * .65f + pose.mjRot

        val fusion = if (outline) 0f else ((level - 55f) / 26f).coerceIn(0f, 1f)
        if (!outline) {
            val dim = if (night > .5f) 1f else .55f
            glow(c, ax, ay - heroH * .55f, 125f, red, (.10f + .40f * night) * dim)
            glow(c, bx, by + mjH * .43f, 120f, blue, (.11f + .36f * night) * dim)
            if (fusion > 0) glow(c, (ax + bx) / 2, (ay + by) / 2, 50f + 28f * fusion, violet,
                fusion * (.12f + .32f * night) * (.92f + .08f * sin(t * 1.35f)))
        }

        look.dark = night > .5f; look.outline = outline
        look.energy = power
        look.tint = if (outline) Color.WHITE else mix(0xffffffff.toInt(), 0xfff4f8ff.toInt(), night)
        look.glow = mix(0xff7dd3fc.toInt(), 0xff8be9ff.toInt(), night)

        // The line Spider-Man hangs from, running up off-screen.
        anchor(pTop, hero, ax, ay, heroH, heroAngle, .455f, .04f)
        web.cord(c, pTop[0], pTop[1], pTop[0] - 22f, -40f, 6f + wind * 2f, if (outline) .55f else .9f, look, t, seed = 3, thickness = 1.7f)

        // Afterimages while he dives.
        if (pose.ghost > .02f) for (g in 3 downTo 1) {
            ghostPose.set(rescue, progress - g * .035f)
            resolve(ghostPose, pb)
            figure(c, hero, pb[0], pb[1], heroH, -3f + ghostPose.heroRot, t, unit, false,
                pose.ghost * (.32f - g * .08f), heroLight, 0f, false)
        }
        figure(c, hero, ax, ay, heroH, heroAngle, t, unit, outline, 1f, heroLight, fusion, true)
        figure(c, mj, bx, by, mjH, mjAngle, t + .9f, unit, outline, 1f, mjLight, fusion, true)

        // The web between them: wrist to wrist.
        anchor(pa, hero, ax, ay, heroH, heroAngle, .50f, .945f)
        anchor(pb, mj, bx, by, mjH, mjAngle, .705f, .115f)
        val bend = wind * 1.8f + (1 - power) * 5f
        val normal = (1 - pose.webHide) * (1 - broken)
        if (normal > .004f) {
            web.cord(c, pa[0], pa[1], pb[0], pb[1], bend, normal, look, t, seed = 1)
            web.pulses(c, normal * power, t, look)
            web.splat(c, pb[0], pb[1], 7.5f, mjAngle * .02f + .4f, normal, look, seed = 5)
        }
        val frayed = max(broken * (1 - pose.webHide), pose.snap)
        if (frayed > .004f) {
            val sway = sin(t * 1.76f) * 4.4f
            val dx = pb[0] - pa[0]; val dy = pb[1] - pa[1]
            web.frayed(c, pa[0], pa[1], pa[0] + dx * .36f + sway - 4f, pa[1] + dy * .36f, frayed, look, t, 1)
            web.frayed(c, pb[0], pb[1], pb[0] - dx * .33f - sway + 6f, pb[1] - dy * .33f, frayed, look, t, 2)
        }
        if (pose.shot >= 0f && pose.shotAlpha > .004f) {
            web.cord(c, pa[0], pa[1], pb[0], pb[1], bend * .3f, pose.shotAlpha, look, t, seed = 9,
                thickness = 1.9f, upTo = pose.shot, vibration = pose.vibration)
            if (pose.shot >= 1f) {
                web.pulses(c, pose.shotAlpha * .8f, t * 2.5f, look)
                web.splat(c, pb[0], pb[1], 9f, .3f, pose.shotAlpha, look, seed = 11, grow = pose.splat)
            }
        }

        if (!outline) {
            // Spider-sense: the tingle around his head the moment she slips.
            if (pose.sense > .02f) {
                anchor(pHead, hero, ax, ay, heroH, heroAngle, .54f, .52f)
                senses(c, pHead[0], pHead[1], heroH * .085f, pose.sense, t)
            }
            if (pose.flash >= 0f) burst(c, (pa[0] + pb[0]) / 2, (pa[1] + pb[1]) / 2, pose.flash)
        }

        when {
            outline && hud != Hud.NONE -> drawOutlineHud(c, H, state)
            !outline && hud == Hud.FULL -> drawHud(c, state, H * .905f, 62f, 10.2f, t)
            !outline && hud == Hud.LOCK -> drawHud(c, state, H * .815f, 44f, 8.6f, t)
        }
        c.restore()
    }

    private fun senses(c: Canvas, x: Float, y: Float, r: Float, amount: Float, t: Float) {
        val color = mix(0xff334155.toInt(), Color.WHITE, night)
        paint.shader = null; paint.style = Paint.Style.STROKE; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 1.5f; paint.color = color; paint.alpha = (255 * amount).roundToInt()
        for (side in intArrayOf(-1, 1)) for (j in 0 until 3) {
            val a = (PI.toFloat() * (if (side < 0) 1f else 0f)) + side * (-.55f + j * .55f)
            val r0 = r * 1.5f; val r1 = r * (2.5f + .4f * sin(t * 18f + j))
            path.reset()
            val ca = cos(a); val sa = sin(a); val nxv = -sa; val nyv = ca
            for (s in 0..6) {
                val u = s / 6f; val rr = r0 + (r1 - r0) * u
                val off = (if (s % 2 == 0) 1f else -1f) * r * .16f
                val px = x + ca * rr + nxv * off; val py = y + sa * rr + nyv * off
                if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            c.drawPath(path, paint)
        }
        paint.style = Paint.Style.FILL
    }

    /** The catch: a bloom, a shockwave ring and sparks thrown off the joined hands. */
    private fun burst(c: Canvas, x: Float, y: Float, f: Float) {
        val fade = (1 - f)
        glow(c, x, y, 26f + 70f * f, white, fade * fade * (.55f + .3f * night), 1f)
        glow(c, x, y, 40f + 90f * f, violet, fade * (.35f + .25f * night), 1f)
        val ring = mix(0xff7c3aed.toInt(), 0xfff5d0fe.toInt(), night)
        paint.shader = null; paint.style = Paint.Style.STROKE
        paint.color = ring; paint.alpha = (255 * fade.pow(1.5f) * .85f).roundToInt()
        paint.strokeWidth = 3.2f * fade + .4f
        c.drawCircle(x, y, 10f + 150f * Pose.outCubic(f), paint)
        paint.strokeWidth = 1.2f * fade + .2f; paint.alpha = (255 * fade.pow(2f) * .6f).roundToInt()
        c.drawCircle(x, y, 6f + 92f * Pose.outCubic(f), paint)
        paint.strokeCap = Paint.Cap.ROUND
        val spark = mix(0xffdb2777.toInt(), 0xffffffff.toInt(), night)
        for (i in 0 until 16) {
            val a = i * 2.3999f
            val d0 = 8f + 110f * Pose.outCubic(f) * (.6f + .4f * ((i * 7 % 5) / 4f))
            val len = 10f * fade
            paint.color = spark; paint.alpha = (255 * fade).roundToInt(); paint.strokeWidth = 1.3f
            c.drawLine(x + cos(a) * d0, y + sin(a) * d0, x + cos(a) * (d0 + len), y + sin(a) * (d0 + len), paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawHud(c: Canvas, state: RescueState, baseline: Float, size: Float, sub: Float, t: Float) {
        val text = "${level.roundToInt()}%"
        paint.reset(); paint.isAntiAlias = true; paint.isSubpixelText = true
        paint.typeface = thin; paint.textSize = size; paint.textAlign = Paint.Align.CENTER; paint.letterSpacing = -.02f
        // Embossed: a soft drop, the metallic face, then a light-mode ink pass.
        ink(mix(0xffa3acb9.toInt(), 0xff2a2238.toInt(), night), .9f); c.drawText(text, 0f, baseline + size * .026f, paint)
        ink(Color.WHITE); matrix.setScale(size, 1f); matrix.postTranslate(size * .5f * sin(t * .61f), 0f); metal.setLocalMatrix(matrix)
        paint.shader = metal; c.drawText(text, 0f, baseline, paint); paint.shader = null
        if (night < 1f) { ink(0xff1e2a44.toInt(), (1 - night) * .72f); c.drawText(text, 0f, baseline, paint) }
        if (state.charging) {
            val w = paint.measureText(text)
            bolt(c, w / 2 + size * .16f, baseline - size * .62f, size * .17f)
        }
        paint.typeface = medium; paint.textSize = sub; paint.letterSpacing = .16f
        ink(mix(0xff475569.toInt(), 0xffc4c9d6.toInt(), night))
        c.drawText(state.status, 0f, baseline + sub * 1.95f, paint)
        paint.letterSpacing = 0f
    }

    private fun bolt(c: Canvas, x: Float, y: Float, s: Float) {
        path.reset()
        path.moveTo(x + .15f * s, y - s); path.lineTo(x - .45f * s, y + .12f * s); path.lineTo(x - .02f * s, y + .12f * s)
        path.lineTo(x - .18f * s, y + s); path.lineTo(x + .45f * s, y - .18f * s); path.lineTo(x + .02f * s, y - .18f * s); path.close()
        ink(mix(0xff0ea5e9.toInt(), 0xff8be9ff.toInt(), night), .95f); c.drawPath(path, paint)
    }

    private fun drawOutlineHud(c: Canvas, H: Float, state: RescueState) {
        paint.reset(); paint.isAntiAlias = true
        paint.typeface = light; paint.textSize = 30f; paint.textAlign = Paint.Align.CENTER
        ink(Color.WHITE, .85f)
        c.drawText("${state.level}%", 0f, H * .885f, paint)
        paint.typeface = medium; paint.textSize = 8f; paint.letterSpacing = .2f
        ink(Color.WHITE, .5f); c.drawText(state.status, 0f, H * .885f + 16f, paint)
        paint.letterSpacing = 0f
    }
}
