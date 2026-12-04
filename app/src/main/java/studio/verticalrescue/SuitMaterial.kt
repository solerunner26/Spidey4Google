package studio.verticalrescue

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader

/** Reconstructs the original painted suit at destination resolution in source-pixel coordinates. */
internal class SuitMaterial(bitmap: Bitmap) {
    val shader = RuntimeShader("""
        uniform shader sprite;
        uniform float pixelsPerTexel;
        half4 main(float2 uv) {
            float2 base = floor(uv - 0.5) + 0.5;
            float2 f = uv - base;
            float2 f2 = f*f;
            float2 f3 = f2*f;
            float2 w0 = -0.5*f + f2 - 0.5*f3;
            float2 w1 = 1.0 - 2.5*f2 + 1.5*f3;
            float2 w2 = 0.5*f + 2.0*f2 - 1.5*f3;
            float2 w3 = -0.5*f2 + 0.5*f3;
            half4 result = half4(0);
            for(int y=0;y<4;++y) {
                float wy = y==0?w0.y:(y==1?w1.y:(y==2?w2.y:w3.y));
                for(int x=0;x<4;++x) {
                    float wx = x==0?w0.x:(x==1?w1.x:(x==2?w2.x:w3.x));
                    result += sprite.eval(base+float2(float(x)-1.0,float(y)-1.0))*(wx*wy);
                }
            }
            float alpha=clamp(result.a,0.0,1.0);
            float3 rgb=clamp(result.rgb,0.0,alpha);
            float chroma=max(rgb.r,rgb.b)-rgb.g;
            float dye=smoothstep(0.045,0.19,chroma)*smoothstep(0.5,0.95,alpha);
            // Band-limit the two crossing textile threads as the artwork recedes.
            float2 phase=float2(uv.x*.61+uv.y*.28,uv.y*.63-uv.x*.26)*6.283185;
            float2 footprint=float2(5.59,5.59)/pixelsPerTexel;
            float2 visible=1.0-smoothstep(float2(1.2),float2(3.1),footprint);
            float weave=dot(cos(phase)*visible,float2(.026,.019));
            return half4(clamp(rgb*(1.0+weave*dye),0.0,alpha),alpha);
        }
    """.trimIndent()).apply {
        setInputShader("sprite", BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_NEAREST)
        })
    }
}
