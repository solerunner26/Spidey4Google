package studio.verticalrescue

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

data class RescueState(
    val level: Int,
    val charging: Boolean,
    val dark: Boolean,
    val plugKind: String = ""
) {
    val status: String
        get() = if (charging) when (level) {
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

/** HUD layout targets tuned for Google Pixel 10 Pro (20:9 Super Actua OLED). */
internal enum class Hud { NONE, LOCK, FULL }

/** Decoded once per process with GPU hardware mipmapping enabled for zero render-thread allocations. */
internal object Art {
    class Sheet(
        val tex: Int,
        val norm: Int,
        val line: Int,
        val shadow: Int,
        val shadowPad: Float,
        val handX: Float,
        val handY: Float,
        val aodTint: Int
    )

    val hero = Sheet(
        R.drawable.hero_tex, R.drawable.hero_norm, R.drawable.hero_line,
        R.drawable.hero_shadow, .0851f, .510f, .966f, 0xffffbac8.toInt()
    )
    val mj = Sheet(
        R.drawable.mj_tex, R.drawable.mj_norm, R.drawable.mj_line,
        R.drawable.mj_shadow2, .0839f, .714f, .009f, 0xffbae6fd.toInt()
    )

    private val cache = HashMap<Int, Bitmap>()

    @Synchronized
    fun get(context: Context, id: Int, mipmap: Boolean = true): Bitmap = cache.getOrPut(id) {
        BitmapFactory.decodeResource(
            context.resources,
            id,
            BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ).apply {
            if (mipmap) setHasMipMap(true)
        }
    }
}

/**
 * 2.5D + 3D Normal-Lit Aerial Rescue Renderer for Google Pixel 10 Pro.
 * Features zero-banding AGSL atmosphere, 4K mipmapped sprites, real-time 3D GLB relief normal shading,
 * dynamic plasma web lighting, multi-plane tilt parallax, Pixel 10 Pro safe-zone framing, and smooth
 * cross-dissolve into True Black Bi-Chromatic Charging AOD.
 */
internal class SpideyNeonRenderer(private val context: Context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val matrix = Matrix()
    private val atmosphere = AtmosphereShader()
    private val web = WebRope()
    private val look = WebRope.Look()

    private val thin = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private inner class Figure(val sheet: Art.Sheet) {
        val material = SuitMaterial()
        val tex: Bitmap by lazy { Art.get(context, sheet.tex, mipmap = true) }
        val norm: Bitmap by lazy { Art.get(context, sheet.norm, mipmap = false) }
        val line: Bitmap by lazy { Art.get(context, sheet.line, mipmap = true) }
        val shadow: Bitmap by lazy { Art.get(context, sheet.shadow, mipmap = false) }
        val aspect: Float get() = tex.width / tex.height.toFloat()
        val aodFilter = PorterDuffColorFilter(sheet.aodTint, PorterDuff.Mode.MULTIPLY)
    }

    private val hero = Figure(Art.hero)
    private val mj = Figure(Art.mj)

    private fun burstHalo(color: Int) = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(color, color and 0xffffff or 0x55000000, color and 0xffffff),
        floatArrayOf(0f, .42f, 1f),
        Shader.TileMode.CLAMP
    )

    private val whiteBurst = burstHalo(Color.WHITE)
    private val violetBurst = burstHalo(0xffd946ef.toInt())
    private val metal = LinearGradient(
        -1f, 0f, 1f, 0f,
        intArrayOf(0xffff5c7c.toInt(), 0xfffce7f3.toInt(), Color.WHITE, 0xffbae6fd.toInt(), 0xff38bdf8.toInt()),
        null,
        Shader.TileMode.MIRROR
    )

    private var last = 0L
    private var level = -1f
    private var night = 1f
    private var power = 1f
    private var broken = 0f
    private var aod = -1f
    private var regTop = -1f
    private var regBot = -1f
    private var webCache: Path? = null
    private var webKey = 0L
    private val start = SystemClock.uptimeMillis()
    private val pose = Pose()
    private val ghostPose = Pose()

    // Cached minute clock formatting so AOD / Saver allocates zero strings per frame
    private var cachedMinute = -1L
    private var clockText = ""
    private var dateText = ""
    private val dateObj = Date()

    val transitioning: Boolean
        get() = aod >= 0f && abs(aod - lastTargetAod) > 0.01f
    private var lastTargetAod = 0f

    private fun updateClockIfNeeded() {
        val nowWall = System.currentTimeMillis()
        val minuteBucket = nowWall / 15_000L
        if (minuteBucket == cachedMinute) return
        cachedMinute = minuteBucket
        dateObj.time = nowWall
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        clockText = SimpleDateFormat(pattern, Locale.getDefault()).format(dateObj)
        dateText = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(dateObj).uppercase(Locale.getDefault())
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(a) + (Color.red(b) - Color.red(a)) * u).roundToInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * u).roundToInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * u).roundToInt()
        )
    }

    private fun ink(color: Int, alpha: Float = 1f) {
        paint.shader = null
        paint.xfermode = null
        paint.colorFilter = null
        paint.style = Paint.Style.FILL
        paint.color = color
        paint.alpha = (255f * alpha.coerceIn(0f, 1f)).roundToInt()
    }

    private fun glow(c: Canvas, x: Float, y: Float, r: Float, shader: Shader, strength: Float) {
        if (strength <= .003f) return
        ink(Color.WHITE, strength)
        c.save()
        c.translate(x, y)
        c.scale(r, r)
        paint.shader = shader
        c.drawCircle(0f, 0f, 1f, paint)
        c.restore()
        paint.shader = null
    }

    /** Maps normalized texture UV (u, v) of a character to scene space. */
    private fun anchor(out: FloatArray, f: Figure, x: Float, y: Float, h: Float, angle: Float, u: Float, v: Float) {
        val w = h * f.aspect
        val lx = (u - f.sheet.handX) * w
        val ly = (v - f.sheet.handY) * h
        val a = Math.toRadians(angle.toDouble())
        val cs = cos(a).toFloat()
        val sn = sin(a).toFloat()
        out[0] = x + lx * cs - ly * sn
        out[1] = y + lx * sn + ly * cs
    }

    /** Maps a scene-space point back into a character's normalized UV space for 3D point lighting. */
    private fun sceneToUv(out: FloatArray, f: Figure, x: Float, y: Float, h: Float, angle: Float, sx: Float, sy: Float) {
        val w = max(1f, h * f.aspect)
        val dx = sx - x
        val dy = sy - y
        val a = Math.toRadians(-angle.toDouble())
        val cs = cos(a).toFloat()
        val sn = sin(a).toFloat()
        val lx = dx * cs - dy * sn
        val ly = dx * sn + dy * cs
        out[0] = lx / w + f.sheet.handX
        out[1] = ly / h + f.sheet.handY
    }

    private class LightRig(
        val d1x: Float, val d1y: Float, val c1: Int,
        val d2x: Float, val d2y: Float, val c2: Int,
        val kx: Float, val ky: Float
    )

    private val heroRig = LightRig(-1.6f, -2.6f, 0xffff4d6d.toInt(), .6f, 2.8f, 0xffe879f9.toInt(), -0.35f, -0.45f)
    private val mjRig = LightRig(1.8f, 2.4f, 0xff38bdf8.toInt(), -.4f, -2.8f, 0xffe879f9.toInt(), 0.32f, 0.38f)
    private val uvTmp = FloatArray(2)

    private fun drawFigure(
        c: Canvas, f: Figure, x: Float, y: Float, h: Float, angle: Float,
        t: Float, unit: Float, aodAmt: Float, alpha: Float, rig: LightRig,
        fusion: Float, pointSceneX: Float, pointSceneY: Float, pointColor: Int, pointIntensity: Float,
        tiltX: Float, tiltY: Float, castShadow: Boolean
    ) {
        val w = h * f.aspect
        val l = -w * f.sheet.handX
        val top = -h * f.sheet.handY
        val solidAlpha = alpha * (1f - aodAmt)

        c.save()
        c.translate(x, y)
        c.rotate(angle)

        if (solidAlpha > 0.005f) {
            if (castShadow) {
                val pad = h * f.sheet.shadowPad
                val ox = w * .10f + 7.5f - tiltX * 3.5f
                val oy = h * .05f + 5.5f - tiltY * 3.0f
                ink(Color.WHITE, solidAlpha * (.22f + .14f * (1f - night)))
                rect.set(l - pad + ox, top - pad + oy, l + w + pad + ox, top + h + pad + oy)
                c.drawBitmap(f.shadow, null, rect, paint)
            }

            if (c.isHardwareAccelerated) {
                sceneToUv(uvTmp, f, x, y, h, angle, pointSceneX, pointSceneY)
                val texelPerScene = f.tex.height / max(1f, h)
                val rimScale = texelPerScene * 0.58f
                val phase = (t % 8.2f) / 8.2f
                val sweepOn = phase < .34f
                f.material.bind(f.tex, f.norm)
                f.material.light(
                    dx1 = rig.d1x * rimScale, dy1 = rig.d1y * rimScale, c1 = rig.c1, a1 = .32f + .48f * night,
                    dx2 = rig.d2x * rimScale, dy2 = rig.d2y * rimScale, c2 = rig.c2, a2 = fusion * (.28f + .38f * night),
                    keyX = rig.kx + tiltX * 0.48f, keyY = rig.ky + tiltY * 0.42f, keyZ = 0.82f,
                    pointU = uvTmp[0], pointV = uvTmp[1], pointColor = pointColor, pointStrength = pointIntensity,
                    sweep = if (sweepOn) -0.35f + phase / .34f * 1.85f else -9f,
                    sweepAmt = if (sweepOn) .18f + .10f * (1f - night) else 0f,
                    contrast = .16f,
                    alphaGain = solidAlpha
                )
                ink(Color.WHITE, 1f)
                c.save()
                c.translate(l, top)
                c.scale(w / f.tex.width, h / f.tex.height)
                paint.shader = f.material.shader
                c.drawRect(0f, 0f, f.tex.width.toFloat(), f.tex.height.toFloat(), paint)
                paint.shader = null
                c.restore()
            } else {
                ink(Color.WHITE, solidAlpha)
                rect.set(l, top, l + w, top + h)
                c.drawBitmap(f.tex, null, rect, paint)
            }
        }

        // Bi-chromatic Charging AOD luminous line art (smoothly cross-dissolves in as aodAmt -> 1)
        if (aodAmt > 0.005f) {
            ink(Color.WHITE, alpha * aodAmt * (0.78f + 0.16f * power))
            paint.colorFilter = f.aodFilter
            rect.set(l, top, l + w, top + h)
            c.drawBitmap(f.line, null, rect, paint)
            paint.colorFilter = null
        }

        c.restore()
    }

    /** Architectural Spider-Web stretching across the top-left sky plane with deep parallax. */
    private fun backdropWeb(c: Canvas, W: Float, H: Float, aodAmt: Float, px: Float, py: Float) {
        val key = (W.roundToInt().toLong() shl 20) or H.roundToInt().toLong()
        val p = webCache.takeIf { webKey == key } ?: Path().also { wp ->
            val ox = -W / 2f - 24f
            val oy = -30f
            val spokes = 12
            val angles = FloatArray(spokes) { i ->
                (5f + i * 85f / (spokes - 1)) * PI.toFloat() / 180f + (if (i % 2 == 0) .014f else -.018f)
            }
            val reach = hypot(W, H) * 1.15f
            for (a in angles) {
                wp.moveTo(ox, oy)
                wp.lineTo(ox + cos(a) * reach, oy + sin(a) * reach)
            }
            var r = 32f
            var ring = 0
            while (r < reach) {
                for (i in 0 until spokes - 1) {
                    val a0 = angles[i]
                    val a1 = angles[i + 1]
                    val am = (a0 + a1) / 2f
                    val wob = 1f + .028f * sin(ring * 1.7f + i * 2.3f)
                    wp.moveTo(ox + cos(a0) * r * wob, oy + sin(a0) * r * wob)
                    wp.quadTo(ox + cos(am) * r * .90f, oy + sin(am) * r * .90f, ox + cos(a1) * r, oy + sin(a1) * r)
                }
                r *= 1.26f
                r += 8f
                ring++
            }
            webCache = wp
            webKey = key
        }
        val ox = -W / 2f - 24f
        val oy = -30f
        val base = if (aodAmt > .6f) 0xffbae6fd.toInt() else mix(0xff64748b.toInt(), 0xffd6e4ff.toInt(), night)
        val strength = (0.058f + 0.030f * (1f - night)) * (1f - 0.35f * aodAmt)
        c.save()
        c.translate(px, py)
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .72f
        paint.shader = RadialGradient(
            ox, oy, hypot(W, H) * .95f,
            intArrayOf(base, base and 0xffffff or 0x66000000, base and 0xffffff),
            floatArrayOf(0f, .55f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.alpha = (255f * strength).roundToInt()
        c.drawPath(p, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG
        c.restore()
    }

    /** Multi-depth atmospheric updraft motes & charging aurora embers; stretches into speed lines during dives. */
    private fun motes(c: Canvas, W: Float, H: Float, t: Float, streak: Float, chargeBoost: Float, alphaScale: Float, px: Float, py: Float) {
        if (alphaScale <= .01f) return
        c.save()
        c.translate(px, py)
        val baseColor = mix(0xff94a3b8.toInt(), 0xffcfe0ff.toInt(), night)
        for (i in 0 until 36) {
            val sx = ((i * 0.61803f) % 1f) - .5f
            val speed = 18f + (i * 37 % 23) + streak * 430f + chargeBoost * 18f
            val y = H - ((i * 97.3f + t * speed) % (H + 140f)) + 70f
            val x = sx * W * 1.05f + sin(t * .7f + i) * 3.5f
            val size = .55f + (i * 13 % 7) / 8.5f
            val isAccent = night > .5f && (i % 5 == 0)
            val col = when {
                !isAccent -> baseColor
                i % 10 == 0 -> 0xffff5c8a.toInt()
                else -> 0xff5eead4.toInt()
            }
            val a = alphaScale * (.10f + .16f * night) * (.42f + .58f * ((i * 29 % 11) / 10f))
            if (streak > .02f) {
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = size * .85f
                paint.shader = null
                paint.color = col
                paint.alpha = (255f * min(1f, a + streak * .36f * alphaScale)).roundToInt()
                c.drawLine(x, y, x, y + 4f + streak * (62f + (i * 17 % 70)), paint)
                paint.style = Paint.Style.FILL
            } else {
                ink(col, a)
                c.drawCircle(x, y, size, paint)
            }
        }
        c.restore()
    }

    private val pa = FloatArray(2)
    private val pb = FloatArray(2)
    private val pTop = FloatArray(2)
    private val pHead = FloatArray(2)
    private val pPulse = FloatArray(2)

    fun draw(
        c: Canvas,
        state: RescueState,
        width: Int = c.width,
        height: Int = c.height,
        hud: Hud = Hud.FULL,
        rescue: Rescue? = null,
        progress: Float = 0f,
        aodTarget: Float = 0f,
        tiltX: Float = 0f,
        tiltY: Float = 0f,
        showClock: Boolean = false,
        showGuides: Boolean = false,
        reducedMotion: Boolean = false
    ) {
        if (width <= 0 || height <= 0) return
        val now = SystemClock.uptimeMillis()
        val dtMs = if (last == 0L) 16L else (now - last).coerceIn(1L, 120L)
        val k = if (last == 0L) 1f else 1f - exp(-dtMs.toFloat() / 220f)
        val kAod = if (last == 0L || aod < 0f) 1f else 1f - exp(-dtMs.toFloat() / 680f)
        last = now
        lastTargetAod = aodTarget

        val t = if (reducedMotion) 0f else ((now - start) % 3600000L) / 1000f
        if (level < 0f) level = state.level.toFloat()
        if (aod < 0f) aod = aodTarget
        level += (state.level - level) * k
        aod = (aod + (aodTarget - aod) * kAod).coerceIn(0f, 1f)
        val effectiveDark = state.dark || aod > 0.5f
        night += ((if (effectiveDark) 1f else 0f) - night) * k
        power += ((if (state.charging) 1f else 0f) - power) * k
        broken += ((if (!state.charging && state.level <= 15) 1f else 0f) - broken) * k

        val unit = min(width / 360f, height / 780f)
        val W = width / unit
        val H = height / unit

        // Lissajous OLED pixel-protection drift (gentle micro-drift in Neon, wider slow orbit in AOD)
        val minutePhase = (now / 1000.0) * (2.0 * Math.PI / 240.0)
        val driftX = (1.6f * sin(t * .11f) * (1f - aod)) + (aod * 7.5f * sin(minutePhase * 3.0).toFloat())
        val driftY = (1.9f * sin(t * .087f) * (1f - aod)) + (aod * 9.5f * cos(minutePhase * 2.0).toFloat())

        if (!reducedMotion && aod < 0.98f) pose.set(rescue, progress) else pose.clear()

        // Pixel 10 Pro Safe-Zone Banding:
        // - Hud.LOCK: 0.215..0.735 clears Camera Cutout (0..0.04), Lock Clock (0.05..0.20) & UDFPS Sensor (0.76..0.84)!
        // - AOD / Clock Saver: 0.225..0.815 clears Ambient Clock at top & Battery Pill at bottom!
        // - Hud.FULL: 0.055..0.790 gives maximum dramatic height above the embossed Battery HUD!
        // - Hud.NONE (Home Screen): 0.085..0.915 fills the open canvas gracefully!
        val wantClock = showClock
        val (bandTop, bandBot) = when {
            wantClock -> .225f to .815f
            aod > 0.15f -> .110f to .835f
            hud == Hud.LOCK -> .212f to .738f
            hud == Hud.FULL -> .055f to .790f
            else -> .085f to .915f
        }
        if (regTop < 0f) { regTop = bandTop; regBot = bandBot }
        regTop += (bandTop - regTop) * k
        regBot += (bandBot - regBot) * k
        val top = regTop * H
        val bottom = regBot * H

        val p = level / 100f
        val ease = p * p * (3f - 2f * p)
        val h0 = min(H, 860f)
        val shrink = 1f - .075f * (1f - ease)
        var heroH = .335f * h0 * shrink
        var mjH = .266f * h0 * shrink
        var gap = h0 * (.005f + .265f * (1f - ease))
        val extent = heroH * .97f + gap + mjH * .99f
        val fit = min(1f, (bottom - top) / max(1f, extent))
        heroH *= fit
        mjH *= fit
        gap *= fit

        val wind = if (reducedMotion) 0f else sin(t * .91f) * (2.3f - power * 1.45f)
        val breathe = if (reducedMotion) 0f else sin(t * 1.28f) * 1.35f
        val ay0 = (top + bottom) / 2f - (heroH * .97f + gap + mjH * .99f) / 2f + heroH * .97f + breathe
        val by0 = ay0 + gap
        val ax0 = 8f + (-14f * (1f - ease) + wind) + tiltX * 3.2f
        val bx0 = 8f + (12f * (1f - ease) - wind * .62f) + tiltX * 4.6f
        val clasp = h0 * .005f

        fun resolveHero(q: Pose, out: FloatArray) {
            val mjFree = by0 + q.fall * h0 + tiltY * 3.2f
            val hy = ay0 + tiltY * 2.2f + q.heroDy * h0 + q.dive * (mjFree - clasp - ay0)
            val hx = ax0 + q.dive * (bx0 - 3f - ax0)
            out[0] = hx
            out[1] = hy
        }
        resolveHero(pose, pa)
        val ax = pa[0]
        val ay = pa[1]
        val mjFree = by0 + pose.fall * h0 + tiltY * 3.2f
        val bx = bx0 + (ax + 3f - bx0) * pose.join
        val by = mjFree + (ay + clasp - mjFree) * pose.join
        val heroAngle = -3f + wind * .55f + pose.heroRot - tiltX * 1.4f
        val mjAngle = 2.6f - wind * .62f + pose.mjRot + tiltX * 1.8f

        val fusionRaw = ((level - 52f) / 28f).coerceIn(0f, 1f)
        val fusion = max(fusionRaw, pose.surge * 0.85f) * (.93f + .07f * sin(t * 1.4f))
        val chargeEnergy = (power * 0.7f + pose.surge).coerceIn(0f, 1.5f)
        val originX = width / 2f + driftX * unit
        val originY = driftY * unit

        // 1. Background: Hardware AGSL zero-banding volumetric shader (or pure #000000 in full AOD)
        if (aod >= 0.998f || !c.isHardwareAccelerated) {
            if (aod >= 0.998f) c.drawColor(Color.BLACK)
            else c.drawColor(mix(0xfff8fafc.toInt(), 0xff03040a.toInt(), night))
        } else {
            atmosphere.update(
                width = width.toFloat(), height = height.toFloat(),
                originX = originX, originY = originY, unit = unit,
                night = night, aod = aod, time = t,
                hx = ax, hy = ay - heroH * .54f, hr = 128f,
                mx = bx, my = by + mjH * .42f, mr = 122f,
                cx = (ax + bx) * .5f, cy = (ay + by) * .5f, cr = 52f + 30f * fusion,
                fusion = fusion, chargeEnergy = chargeEnergy
            )
            paint.reset()
            paint.shader = atmosphere.shader
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            paint.shader = null
            paint.flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG
        }

        c.save()
        c.translate(originX, originY)
        c.scale(unit, unit)

        // 2. Deep plane: architectural corner spider-web + atmospheric motes with multi-plane parallax
        backdropWeb(c, W, H, aod, -tiltX * 4.2f, -tiltY * 3.0f)
        if (aod < 0.96f) {
            motes(c, W, H, t, pose.streak, chargeEnergy, 1f - aod, -tiltX * 1.8f, -tiltY * 1.4f)
        }

        // 3. Top suspension line Spider-Man hangs from
        look.dark = night > .5f
        look.aod = aod
        look.energy = power
        look.surge = pose.surge
        look.tint = mix(0xffffffff.toInt(), 0xfff4f8ff.toInt(), night)
        look.glow = if (pose.surge > .15f) 0xffe879f9.toInt() else mix(0xff38bdf8.toInt(), 0xff8be9ff.toInt(), night)

        anchor(pTop, hero, ax, ay, heroH, heroAngle, .455f, .04f)
        web.cord(c, pTop[0], pTop[1], pTop[0] - 20f, -45f, 5.5f + wind * 1.8f, if (aod > .5f) .52f else .90f, look, t, seed = 3, thickness = 1.65f)

        // Compute wrist-to-wrist coordinates and dynamic 3D point-light position before shading figures!
        anchor(pa, hero, ax, ay, heroH, heroAngle, .50f, .945f)
        anchor(pb, mj, bx, by, mjH, mjAngle, .705f, .115f)
        pPulse[0] = (pa[0] + pb[0]) * .5f
        pPulse[1] = (pa[1] + pb[1]) * .5f
        if (power > .05f) {
            val leadU = (t * (.58f + pose.surge * 1.15f)) % 1f
            pPulse[0] = pa[0] + (pb[0] - pa[0]) * leadU
            pPulse[1] = pa[1] + (pb[1] - pa[1]) * leadU
        }
        val pointCol = if (fusion > .25f) 0xfff0abfc.toInt() else 0xff7dd3fc.toInt()
        val pointInt = (0.20f + 0.55f * max(power, fusion) + 0.65f * pose.surge) * (.45f + .55f * night)

        // 4. Dive afterimages
        if (pose.ghost > .02f && aod < .5f) {
            for (g in 3 downTo 1) {
                ghostPose.set(rescue, progress - g * .035f)
                resolveHero(ghostPose, pHead)
                drawFigure(
                    c, hero, pHead[0], pHead[1], heroH, -3f + ghostPose.heroRot, t, unit,
                    0f, pose.ghost * (.32f - g * .08f) * (1f - aod), heroRig,
                    0f, pPulse[0], pPulse[1], pointCol, 0f, tiltX, tiltY, false
                )
            }
        }

        // 5. Render 4K 3D normal-lit Hero & MJ
        drawFigure(
            c, hero, ax, ay, heroH, heroAngle, t, unit, aod, 1f, heroRig,
            fusion, pPulse[0], pPulse[1], pointCol, pointInt, tiltX, tiltY, true
        )
        drawFigure(
            c, mj, bx, by, mjH, mjAngle, t + .9f, unit, aod, 1f, mjRig,
            fusion, pPulse[0], pPulse[1], pointCol, pointInt, tiltX, tiltY, true
        )

        // 6. Braided silk tether, plasma energy pulses, snap fray & unlock web-shot
        val bend = wind * 1.8f + (1f - power) * 4.8f
        val normal = (1f - pose.webHide) * (1f - broken)
        if (normal > .004f) {
            web.cord(c, pa[0], pa[1], pb[0], pb[1], bend, normal, look, t, seed = 1, vibration = pose.vibration)
            web.pulses(c, normal * max(power, pose.surge), t, look, null)
            web.splat(c, pb[0], pb[1], 7.4f, mjAngle * .02f + .4f, normal, look, seed = 5)
        }
        val frayed = max(broken * (1f - pose.webHide), pose.snap)
        if (frayed > .004f) {
            val sway = sin(t * 1.76f) * 4.4f
            val dx = pb[0] - pa[0]
            val dy = pb[1] - pa[1]
            web.frayed(c, pa[0], pa[1], pa[0] + dx * .36f + sway - 4f, pa[1] + dy * .36f, frayed, look, t, 1)
            web.frayed(c, pb[0], pb[1], pb[0] - dx * .33f - sway + 6f, pb[1] - dy * .33f, frayed, look, t, 2)
        }
        if (pose.shot >= 0f && pose.shotAlpha > .004f) {
            web.cord(
                c, pa[0], pa[1], pb[0], pb[1], bend * .3f, pose.shotAlpha, look, t,
                seed = 9, thickness = 1.9f, upTo = pose.shot, vibration = pose.vibration
            )
            if (pose.shot >= 1f) {
                web.pulses(c, pose.shotAlpha * .85f, t * 2.4f, look, null)
                web.splat(c, pb[0], pb[1], 9f, .3f, pose.shotAlpha, look, seed = 11, grow = pose.splat)
            }
        }

        // 7. Spider-Sense electric tingle & Catch/Surge shockwave bloom
        if (aod < 0.85f) {
            val fxScale = 1f - aod
            if (pose.sense > .02f) {
                anchor(pHead, hero, ax, ay, heroH, heroAngle, .54f, .52f)
                drawSpiderSense(c, pHead[0], pHead[1], heroH * .085f, pose.sense * fxScale, t)
            }
            if (pose.flash >= 0f) {
                val fxX = if (rescue == Rescue.SURGE) pa[0] else (pa[0] + pb[0]) * .5f
                val fxY = if (rescue == Rescue.SURGE) pa[1] else (pa[1] + pb[1]) * .5f
                drawBurst(c, fxX, fxY, pose.flash, fxScale)
            }
        }

        // 8. Top Clock (Screen Saver & Charging AOD) + Surface-Specific Battery HUD
        if (wantClock) {
            drawAmbientClock(c, H, max(aod, if (showClock) 1f else 0f))
        }

        when {
            aod > 0.02f && hud != Hud.NONE -> {
                if (aod < 0.98f) {
                    if (hud == Hud.LOCK) drawLockCapsuleHud(c, H, state, t, 1f - aod)
                    else drawFullHud(c, state, H * .905f, 60f, 10.2f, t, 1f - aod)
                }
                drawAodHud(c, H, state, aod)
            }
            hud == Hud.FULL -> drawFullHud(c, state, H * .905f, 60f, 10.2f, t, 1f)
            hud == Hud.LOCK -> drawLockCapsuleHud(c, H, state, t, 1f)
            else -> {}
        }

        c.restore()

        // 9. Optional Pixel 10 Pro Hardware Safe-Zone Blueprint Overlay (Studio Preview)
        if (showGuides) {
            drawPixel10ProGuides(c, width.toFloat(), height.toFloat(), unit)
        }
    }

    private fun drawSpiderSense(c: Canvas, x: Float, y: Float, r: Float, amount: Float, t: Float) {
        val color = mix(0xffef4444.toInt(), Color.WHITE, night * .75f)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 1.55f
        paint.color = color
        paint.alpha = (255f * amount.coerceIn(0f, 1f)).roundToInt()
        for (side in intArrayOf(-1, 1)) for (j in 0 until 3) {
            val a = (PI.toFloat() * (if (side < 0) 1f else 0f)) + side * (-.55f + j * .55f)
            val r0 = r * 1.48f
            val r1 = r * (2.55f + .42f * sin(t * 19f + j))
            path.reset()
            val ca = cos(a)
            val sa = sin(a)
            val nxv = -sa
            val nyv = ca
            for (s in 0..6) {
                val u = s / 6f
                val rr = r0 + (r1 - r0) * u
                val off = (if (s % 2 == 0) 1f else -1f) * r * .17f
                val px = x + ca * rr + nxv * off
                val py = y + sa * rr + nyv * off
                if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            c.drawPath(path, paint)
        }
        paint.style = Paint.Style.FILL
    }

    private fun drawBurst(c: Canvas, x: Float, y: Float, f: Float, alphaScale: Float) {
        val fade = (1f - f) * alphaScale
        glow(c, x, y, 26f + 72f * f, whiteBurst, fade * fade * (.58f + .30f * night))
        glow(c, x, y, 42f + 92f * f, violetBurst, fade * (.36f + .26f * night))
        val ring = mix(0xff7c3aed.toInt(), 0xfff5d0fe.toInt(), night)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.color = ring
        paint.alpha = (255f * (fade.pow(1.5f) * .85f).coerceIn(0f, 1f)).roundToInt()
        paint.strokeWidth = 3.2f * fade + .4f
        c.drawCircle(x, y, 10f + 152f * Pose.outCubic(f), paint)
        paint.strokeWidth = 1.2f * fade + .2f
        paint.alpha = (255f * (fade.pow(2f) * .60f).coerceIn(0f, 1f)).roundToInt()
        c.drawCircle(x, y, 6f + 94f * Pose.outCubic(f), paint)
        paint.strokeCap = Paint.Cap.ROUND
        val spark = mix(0xffdb2777.toInt(), Color.WHITE, night)
        for (i in 0 until 16) {
            val a = i * 2.3999f
            val d0 = 8f + 112f * Pose.outCubic(f) * (.6f + .4f * ((i * 7 % 5) / 4f))
            val len = 10.5f * fade
            paint.color = spark
            paint.alpha = (255f * fade.coerceIn(0f, 1f)).roundToInt()
            paint.strokeWidth = 1.3f
            c.drawLine(x + cos(a) * d0, y + sin(a) * d0, x + cos(a) * (d0 + len), y + sin(a) * (d0 + len), paint)
        }
        paint.style = Paint.Style.FILL
    }

    /** Pixel 10 Pro Ambient / Dock Clock & Date positioned cleanly in the top safe zone. */
    private fun drawAmbientClock(c: Canvas, H: Float, alpha: Float) {
        updateClockIfNeeded()
        val yClock = H * 0.132f
        paint.reset()
        paint.isAntiAlias = true
        paint.isSubpixelText = true
        paint.typeface = thin
        paint.textSize = 54f
        paint.textAlign = Paint.Align.CENTER
        paint.letterSpacing = -0.02f
        val clockCol = if (aod > 0.5f) 0xfff1f5f9.toInt() else mix(0xff0f172a.toInt(), 0xfff8fafc.toInt(), night)
        ink(clockCol, alpha * (if (aod > 0.5f) 0.88f else 0.94f))
        c.drawText(clockText, 0f, yClock, paint)

        paint.typeface = medium
        paint.textSize = 9.8f
        paint.letterSpacing = 0.18f
        val subCol = if (aod > 0.5f) 0xff94a3b8.toInt() else mix(0xff475569.toInt(), 0xffcbd5e1.toInt(), night)
        ink(subCol, alpha * 0.72f)
        c.drawText(dateText, 0f, yClock + 19f, paint)
        paint.letterSpacing = 0f
    }

    /** Full embossed metallic Battery HUD for Screen Saver & Studio Sandbox. */
    private fun drawFullHud(c: Canvas, state: RescueState, baseline: Float, size: Float, sub: Float, t: Float, alpha: Float) {
        if (alpha <= .01f) return
        val text = "${level.roundToInt()}%"
        paint.reset()
        paint.isAntiAlias = true
        paint.isSubpixelText = true
        paint.typeface = thin
        paint.textSize = size
        paint.textAlign = Paint.Align.CENTER
        paint.letterSpacing = -.02f

        ink(mix(0xffa3acb9.toInt(), 0xff2a2238.toInt(), night), .9f * alpha)
        c.drawText(text, 0f, baseline + size * .026f, paint)

        ink(Color.WHITE, alpha)
        matrix.setScale(size, 1f)
        matrix.postTranslate(size * .5f * sin(t * .61f), 0f)
        metal.setLocalMatrix(matrix)
        paint.shader = metal
        c.drawText(text, 0f, baseline, paint)
        paint.shader = null

        if (night < 1f) {
            ink(0xff1e2a44.toInt(), (1f - night) * .72f * alpha)
            c.drawText(text, 0f, baseline, paint)
        }
        if (state.charging) {
            val w = paint.measureText(text)
            drawBolt(c, w / 2f + size * .16f, baseline - size * .62f, size * .17f, alpha)
        }

        paint.typeface = medium
        paint.textSize = sub
        paint.letterSpacing = .16f
        val statusLabel = if (state.charging && state.plugKind.isNotEmpty()) "${state.status} · ${state.plugKind}" else state.status
        ink(mix(0xff475569.toInt(), 0xffc4c9d6.toInt(), night), alpha)
        c.drawText(statusLabel, 0f, baseline + sub * 1.95f, paint)
        paint.letterSpacing = 0f
    }

    /**
     * Sleek Lock Screen Battery Capsule positioned at 0.918H — safely BELOW Pixel 10 Pro's
     * Ultrasonic Fingerprint Sensor (0.76..0.84H) and centered between left & right lock shortcuts!
     */
    private fun drawLockCapsuleHud(c: Canvas, H: Float, state: RescueState, t: Float, alpha: Float) {
        if (alpha <= .01f) return
        val cy = H * 0.916f
        val pct = "${level.roundToInt()}%"
        val label = "$pct  ·  ${state.status}"

        paint.reset()
        paint.isAntiAlias = true
        paint.isSubpixelText = true
        paint.typeface = medium
        paint.textSize = 9.4f
        paint.letterSpacing = 0.11f
        val textW = paint.measureText(label) + (if (state.charging) 14f else 0f)
        val padH = 14f
        val pillH = 24f
        val pillW = textW + padH * 2f

        rect.set(-pillW / 2f, cy - pillH / 2f, pillW / 2f, cy + pillH / 2f)
        val bgCol = mix(0xddeff4fa.toInt(), 0xcc0d101c.toInt(), night)
        val strokeCol = if (state.charging) mix(0xff0284c7.toInt(), 0xff38bdf8.toInt(), night)
        else mix(0xffcbd5e1.toInt(), 0xff2e3448.toInt(), night)

        ink(bgCol, alpha * 0.84f)
        c.drawRoundRect(rect, pillH / 2f, pillH / 2f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.85f
        paint.color = strokeCol
        paint.alpha = (255f * alpha * (if (state.charging) 0.55f + 0.20f * sin(t * 2.4f) else 0.42f)).roundToInt()
        c.drawRoundRect(rect, pillH / 2f, pillH / 2f, paint)
        paint.style = Paint.Style.FILL

        var startX = -textW / 2f
        if (state.charging) {
            drawBolt(c, startX + 4.5f, cy, 4.8f, alpha)
            startX += 13f
        }
        paint.textAlign = Paint.Align.LEFT
        ink(mix(0xff0f172a.toInt(), 0xfff1f5f9.toInt(), night), alpha * 0.94f)
        c.drawText(label, startX, cy + 3.3f, paint)
        paint.letterSpacing = 0f
    }

    /** Minimalist True Black Charging AOD HUD with low OLED pixel ratio. */
    private fun drawAodHud(c: Canvas, H: Float, state: RescueState, alpha: Float) {
        if (alpha <= .01f) return
        val y = H * 0.892f
        paint.reset()
        paint.isAntiAlias = true
        paint.isSubpixelText = true
        paint.typeface = light
        paint.textSize = 26f
        paint.textAlign = Paint.Align.CENTER
        val pct = "${state.level}%"
        ink(0xfff1f5f9.toInt(), alpha * 0.86f)
        c.drawText(pct, 0f, y, paint)

        if (state.charging) {
            val w = paint.measureText(pct)
            drawBolt(c, w / 2f + 8f, y - 9.5f, 5.2f, alpha * 0.90f)
        }

        paint.typeface = medium
        paint.textSize = 8.2f
        paint.letterSpacing = .20f
        val sub = if (state.charging && state.plugKind.isNotEmpty()) "${state.status} · ${state.plugKind}" else state.status
        ink(if (state.charging) 0xff7dd3fc.toInt() else 0xff94a3b8.toInt(), alpha * 0.58f)
        c.drawText(sub, 0f, y + 15.5f, paint)
        paint.letterSpacing = 0f
    }

    private fun drawBolt(c: Canvas, x: Float, y: Float, s: Float, alpha: Float) {
        path.reset()
        path.moveTo(x + .15f * s, y - s)
        path.lineTo(x - .45f * s, y + .12f * s)
        path.lineTo(x - .02f * s, y + .12f * s)
        path.lineTo(x - .18f * s, y + s)
        path.lineTo(x + .45f * s, y - .18f * s)
        path.lineTo(x + .02f * s, y - .18f * s)
        path.close()
        ink(mix(0xff0284c7.toInt(), 0xff7dd3fc.toInt(), night), .95f * alpha)
        c.drawPath(path, paint)
    }

    /** Blueprint Safe-Zone Overlay showing exact Pixel 10 Pro hardware landmarks in Studio Preview. */
    private fun drawPixel10ProGuides(c: Canvas, w: Float, h: Float, unit: Float) {
        paint.reset()
        paint.isAntiAlias = true
        val guideCol = if (night > .5f) 0x6694a3b8 else 0x66334155
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, unit * 0.9f)
        paint.color = guideCol

        // 1. Top Center Camera Punch-Hole (~2.4% y)
        val camR = unit * 9.5f
        c.drawCircle(w * 0.5f, h * 0.024f, camR, paint)

        // 2. Pixel Lock Clock & Smartspace Zone (5% .. 19.5%)
        rect.set(w * 0.14f, h * 0.055f, w * 0.86f, h * 0.192f)
        c.drawRoundRect(rect, unit * 12f, unit * 12f, paint)

        // 3. Pixel 10 Pro Ultrasonic Fingerprint Sensor (y = 79.5%)
        val fpR = unit * 20f
        paint.color = if (night > .5f) 0x8838bdf8.toInt() else 0x880284c7.toInt()
        c.drawCircle(w * 0.5f, h * 0.795f, fpR, paint)
        c.drawCircle(w * 0.5f, h * 0.795f, fpR * 0.45f, paint)

        // 4. Bottom Left & Right Lock Shortcut Circles (y = 91.6%)
        paint.color = guideCol
        val scR = unit * 15f
        c.drawCircle(w * 0.14f, h * 0.916f, scR, paint)
        c.drawCircle(w * 0.86f, h * 0.916f, scR, paint)

        // Labels
        paint.style = Paint.Style.FILL
        paint.typeface = medium
        paint.textSize = unit * 8.2f
        paint.textAlign = Paint.Align.CENTER
        paint.color = guideCol
        c.drawText("PIXEL CLOCK ZONE", w * 0.5f, h * 0.130f, paint)
        paint.color = if (night > .5f) 0xaa7dd3fc.toInt() else 0xaa0284c7.toInt()
        c.drawText("UDFPS SENSOR", w * 0.5f, h * 0.795f + fpR + unit * 11f, paint)
    }
}
