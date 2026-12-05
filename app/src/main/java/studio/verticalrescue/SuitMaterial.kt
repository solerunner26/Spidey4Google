package studio.verticalrescue

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader

/**
 * Full-screen continuous floating-point volumetric backdrop, dual anisotropic neon auras,
 * fusion core, subtle diagonal god-rays, and sub-LSB triangular dithering so Pixel 10 Pro's
 * Super Actua OLED never shows 8-bit gradient banding rings.
 */
internal class AtmosphereShader {
    val shader = RuntimeShader("""
        uniform float2 resolution;
        uniform float2 sceneOrigin;
        uniform float sceneUnit;
        uniform float night;
        uniform float aod;
        uniform float time;
        uniform float2 heroPos;
        uniform float2 mjPos;
        uniform float2 corePos;
        uniform float heroRadius;
        uniform float mjRadius;
        uniform float coreRadius;
        uniform float fusion;
        uniform float chargeEnergy;

        float hash12(float2 p) {
            float3 p3 = fract(float3(p.xyx) * 0.1031);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }

        half4 main(float2 fragCoord) {
            if (aod >= 0.998) {
                return half4(0.0, 0.0, 0.0, 1.0);
            }
            float2 uv = (fragCoord - resolution * 0.5) / max(1.0, length(resolution));
            float vig = clamp(length(uv) * 1.58, 0.0, 1.0);

            // Base studio pearl vs deep AMOLED obsidian space
            float3 lightCenter = float3(0.992, 0.995, 1.000);
            float3 lightEdge   = float3(0.895, 0.916, 0.948);
            float3 darkCenter  = float3(0.032, 0.039, 0.076);
            float3 darkEdge    = float3(0.004, 0.005, 0.012);

            float3 bgLight = mix(lightCenter, lightEdge, smoothstep(0.0, 1.0, vig));
            float3 bgDark  = mix(darkCenter, darkEdge, smoothstep(0.0, 0.95, vig));
            float3 col = mix(bgLight, bgDark, night);

            // Scene-space coordinates matching SpideyNeonRenderer
            float2 sp = (fragCoord - sceneOrigin) / max(0.001, sceneUnit);

            // Subtle diagonal volumetric light shafts from top-left orb-web origin
            float rayCoord = (sp.x * 0.68 - sp.y * 0.34) * 0.024;
            float rays = 0.5 + 0.5 * sin(rayCoord + time * 0.22) * cos(rayCoord * 1.7 - time * 0.15);
            float rayFalloff = exp(-max(0.0, sp.y) / 620.0) * smoothstep(220.0, -160.0, sp.x);
            col += mix(float3(0.012, 0.020, 0.035), float3(0.024, 0.032, 0.062), night) * (rays * rayFalloff);

            // Volumetric Crimson Hero Aura
            float2 dh = (sp - heroPos) / float2(heroRadius, heroRadius * 1.18);
            float rh2 = dot(dh, dh);
            float heroGlow = exp(-rh2 * 2.35) + 0.32 * exp(-rh2 * 0.72);
            float3 crimson = float3(1.00, 0.09, 0.27);

            // Volumetric Electric-Cobalt MJ Aura
            float2 dm = (sp - mjPos) / float2(mjRadius, mjRadius * 1.16);
            float rm2 = dot(dm, dm);
            float mjGlow = exp(-rm2 * 2.35) + 0.32 * exp(-rm2 * 0.72);
            float3 cobalt = float3(0.00, 0.69, 1.00);

            // Violet-Gold Fusion Core between reaching hands
            float2 dc = (sp - corePos) / max(1.0, coreRadius);
            float rc2 = dot(dc, dc);
            float coreGlow = (exp(-rc2 * 2.6) + 0.35 * exp(-rc2 * 0.85)) * fusion;
            float3 violet = mix(float3(0.85, 0.27, 0.94), float3(1.00, 0.62, 0.92), chargeEnergy * 0.45);

            float auraScale = mix(0.11, 0.36 + 0.07 * chargeEnergy, night);
            col = mix(col, crimson, clamp(heroGlow * auraScale, 0.0, 0.75));
            col += crimson * (heroGlow * 0.14 * night);

            col = mix(col, cobalt, clamp(mjGlow * auraScale * 0.94, 0.0, 0.72));
            col += cobalt * (mjGlow * 0.13 * night);

            col += violet * (coreGlow * mix(0.16, 0.48, night));

            // Cross-dissolve smoothly to pure #000000 OLED black when entering Charging AOD
            col *= (1.0 - aod);

            // Sub-LSB triangular dithering eliminates 8-bit OLED Mach banding completely
            float dither = (hash12(fragCoord + fract(time)) - hash12(fragCoord * 1.37 + 7.13)) / 255.0;
            col = clamp(col + dither * (1.0 - aod), 0.0, 1.0);

            return half4(half3(col), 1.0);
        }
    """.trimIndent())

    fun update(
        width: Float, height: Float, originX: Float, originY: Float, unit: Float,
        night: Float, aod: Float, time: Float,
        hx: Float, hy: Float, hr: Float,
        mx: Float, my: Float, mr: Float,
        cx: Float, cy: Float, cr: Float,
        fusion: Float, chargeEnergy: Float
    ) {
        shader.setFloatUniform("resolution", width, height)
        shader.setFloatUniform("sceneOrigin", originX, originY)
        shader.setFloatUniform("sceneUnit", unit)
        shader.setFloatUniform("night", night)
        shader.setFloatUniform("aod", aod)
        shader.setFloatUniform("time", time)
        shader.setFloatUniform("heroPos", hx, hy)
        shader.setFloatUniform("mjPos", mx, my)
        shader.setFloatUniform("corePos", cx, cy)
        shader.setFloatUniform("heroRadius", hr)
        shader.setFloatUniform("mjRadius", mr)
        shader.setFloatUniform("coreRadius", cr)
        shader.setFloatUniform("fusion", fusion)
        shader.setFloatUniform("chargeEnergy", chargeEnergy)
    }
}

/**
 * 3D Normal-Mapped Character Material:
 * Combines 4K hardware-mipmapped albedo texture (`tex`) with 3D GLB relief normal + specular map (`norm`)
 * for real-time 3D directional aura light, dynamic hand-gap point light, silhouette Fresnel rim,
 * tilt-reactive 3D specular highlights, and luxury metallic sheen sweep.
 */
internal class SuitMaterial {
    val shader = RuntimeShader("""
        uniform shader tex;
        uniform shader norm;
        uniform float2 texSize;
        uniform float2 normScale;
        uniform float2 rimStep1;
        uniform float4 rimColor1;
        uniform float2 rimStep2;
        uniform float4 rimColor2;
        uniform float3 keyDir;
        uniform float2 pointUv;
        uniform float4 pointColor;
        uniform float sweep;
        uniform float sweepAmt;
        uniform float contrast;
        uniform float alphaGain;

        half4 main(float2 p) {
            half4 col = tex.eval(p);
            float a = float(col.a);
            if (a < 0.004) return half4(0.0);

            // Sample 3D relief normal + specular mask (stored un-premultiplied with A=1)
            half4 nm = norm.eval(p * normScale);
            float2 nxy = float2(nm.rg) * 2.0 - 1.0;
            float nz = sqrt(max(0.0, 1.0 - dot(nxy, nxy)));
            float3 N = normalize(float3(nxy, nz));
            float specMask = float(nm.b);

            // Un-premultiply for physically accurate 3D lighting
            float3 albedo = clamp(float3(col.rgb) / a, 0.0, 1.0);
            albedo = clamp(mix(albedo, albedo * albedo * (3.0 - 2.0 * albedo), contrast), 0.0, 1.0);

            // 1. 3D directional key + tilt-reactive Blinn-Phong specular highlight
            float3 L1 = normalize(keyDir);
            float ndl1 = max(0.0, dot(N, L1));
            float3 H1 = normalize(L1 + float3(0.0, 0.0, 1.0));
            float spec1 = pow(max(0.0, dot(N, H1)), 22.0) * specMask;

            float3 lit = albedo * (0.86 + 0.24 * ndl1);
            lit += rimColor1.rgb * (spec1 * 0.42 * rimColor1.a);

            // 2. Dynamic 3D point light from the fusion core / traveling web plasma bead
            float2 uv = p / max(float2(1.0), texSize);
            float3 toPoint = float3(pointUv - uv, 0.24);
            float dist2 = dot(toPoint, toPoint);
            float atten = pointColor.a / (1.0 + dist2 * 9.5);
            float3 Lp = normalize(toPoint);
            float ndlp = max(0.0, dot(N, Lp));
            float3 Hp = normalize(Lp + float3(0.0, 0.0, 1.0));
            float specP = pow(max(0.0, dot(N, Hp)), 18.0) * specMask;
            lit += pointColor.rgb * ((albedo * 0.55 + 0.45) * ndlp * atten * 0.65 + specP * atten * 0.55);

            // 3. Silhouette Fresnel rim highlights traced in screen-aligned texel space
            float o1 = 0.5 * float(tex.eval(p + rimStep1).a + tex.eval(p + rimStep1 * 2.2).a);
            float o2 = 0.5 * float(tex.eval(p + rimStep2).a + tex.eval(p + rimStep2 * 2.2).a);
            float r1 = smoothstep(0.0, 0.88, a * (1.0 - o1));
            float r2 = smoothstep(0.0, 0.88, a * (1.0 - o2));
            lit += (1.0 - lit) * rimColor1.rgb * (r1 * rimColor1.a);
            lit += (1.0 - lit) * rimColor2.rgb * (r2 * rimColor2.a);

            // 4. Periodic metallic specular sweep modulated by 3D normal curvature
            float d = uv.x * 0.40 + uv.y + N.x * 0.06 - sweep;
            float band = exp(-d * d * 150.0) * sweepAmt * (0.55 + 0.75 * specMask);
            lit += (1.0 - lit) * band;

            float outA = a * alphaGain;
            float3 premul = clamp(lit, 0.0, 1.0) * outA;
            return half4(half3(premul), half(outA));
        }
    """.trimIndent())

    private var boundTex: Bitmap? = null
    private var boundNorm: Bitmap? = null

    fun bind(texBitmap: Bitmap, normBitmap: Bitmap) {
        if (boundTex !== texBitmap || boundNorm !== normBitmap) {
            boundTex = texBitmap
            boundNorm = normBitmap
            shader.setInputShader("tex", BitmapShader(texBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            })
            shader.setInputShader("norm", BitmapShader(normBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                filterMode = BitmapShader.FILTER_MODE_LINEAR
            })
            shader.setFloatUniform("texSize", texBitmap.width.toFloat(), texBitmap.height.toFloat())
            shader.setFloatUniform(
                "normScale",
                normBitmap.width.toFloat() / texBitmap.width.toFloat(),
                normBitmap.height.toFloat() / texBitmap.height.toFloat()
            )
        }
    }

    fun light(
        dx1: Float, dy1: Float, c1: Int, a1: Float,
        dx2: Float, dy2: Float, c2: Int, a2: Float,
        keyX: Float, keyY: Float, keyZ: Float,
        pointU: Float, pointV: Float, pointColor: Int, pointStrength: Float,
        sweep: Float, sweepAmt: Float, contrast: Float, alphaGain: Float
    ) {
        shader.setFloatUniform("rimStep1", dx1, dy1)
        shader.setFloatUniform("rimColor1", r(c1), g(c1), b(c1), a1)
        shader.setFloatUniform("rimStep2", dx2, dy2)
        shader.setFloatUniform("rimColor2", r(c2), g(c2), b(c2), a2)
        shader.setFloatUniform("keyDir", keyX, keyY, keyZ)
        shader.setFloatUniform("pointUv", pointU, pointV)
        shader.setFloatUniform("pointColor", r(pointColor), g(pointColor), b(pointColor), pointStrength)
        shader.setFloatUniform("sweep", sweep)
        shader.setFloatUniform("sweepAmt", sweepAmt)
        shader.setFloatUniform("contrast", contrast)
        shader.setFloatUniform("alphaGain", alphaGain)
    }

    private fun r(c: Int) = ((c shr 16) and 255) / 255f
    private fun g(c: Int) = ((c shr 8) and 255) / 255f
    private fun b(c: Int) = (c and 255) / 255f
}
