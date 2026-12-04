package studio.verticalrescue

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader

/**
 * Character material: two coloured rim lights traced from the silhouette (key light from
 * the character's aura, fill light from the fusion core) and a moving specular sweep.
 * Sampled in texture pixels; the texture is pre-scaled to the on-screen size.
 */
internal class SuitMaterial {
    val shader = RuntimeShader("""
        uniform shader tex;
        uniform float2 size;
        uniform float2 d1;
        uniform half4 c1;
        uniform float2 d2;
        uniform half4 c2;
        uniform float sweep;
        uniform half sweepAmt;
        uniform half contrast;
        half4 main(float2 p) {
            half4 col = tex.eval(p);
            if (col.a < 0.004) return half4(0);
            half o1 = 0.5 * (tex.eval(p + d1).a + tex.eval(p + d1 * 2.2).a);
            half o2 = 0.5 * (tex.eval(p + d2).a + tex.eval(p + d2 * 2.2).a);
            half3 rgb = col.rgb;
            // Gentle filmic contrast around mid-grey, in premultiplied space.
            half3 un = rgb / col.a;
            un = clamp(mix(un, un * un * (3.0 - 2.0 * un), contrast), 0.0, 1.0);
            rgb = un * col.a;
            half r1 = smoothstep(0.0, 0.9, col.a * (1.0 - o1));
            half r2 = smoothstep(0.0, 0.9, col.a * (1.0 - o2));
            rgb += (col.a - rgb) * c1.rgb * (r1 * c1.a);
            rgb += (col.a - rgb) * c2.rgb * (r2 * c2.a);
            float2 uv = p / size;
            float d = uv.x * 0.42 + uv.y - sweep;
            half band = half(exp(-d * d * 140.0)) * sweepAmt;
            rgb += (col.a - rgb) * band;
            return half4(min(rgb, half3(col.a)), col.a);
        }
    """.trimIndent())

    private var bound: Bitmap? = null

    fun bind(bitmap: Bitmap) {
        if (bound === bitmap) return
        bound = bitmap
        shader.setInputShader("tex", BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        })
        shader.setFloatUniform("size", bitmap.width.toFloat(), bitmap.height.toFloat())
    }

    fun light(dx1: Float, dy1: Float, c1: Int, a1: Float, dx2: Float, dy2: Float, c2: Int, a2: Float,
              sweep: Float, sweepAmt: Float, contrast: Float) {
        shader.setFloatUniform("d1", dx1, dy1)
        shader.setFloatUniform("c1", r(c1), g(c1), b(c1), a1)
        shader.setFloatUniform("d2", dx2, dy2)
        shader.setFloatUniform("c2", r(c2), g(c2), b(c2), a2)
        shader.setFloatUniform("sweep", sweep)
        shader.setFloatUniform("sweepAmt", sweepAmt)
        shader.setFloatUniform("contrast", contrast)
    }

    private fun r(c: Int) = ((c shr 16) and 255) / 255f
    private fun g(c: Int) = ((c shr 8) and 255) / 255f
    private fun b(c: Int) = (c and 255) / 255f
}
