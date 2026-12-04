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

/** Both endpoints are painted in hand-local coordinates, so they stay attached during sway. */
class SpideyNeonRenderer(private val context: Context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val matrix = Matrix()
    private val srcAtop = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
    private val weight = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val display = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private fun bitmap(id: Int) = BitmapFactory.decodeResource(context.resources, id)
    private class Figure(val texture: Bitmap, val shadow: Bitmap, val handX: Float, val handY: Float)
    private val hero = Figure(bitmap(R.drawable.spider_man_relit), bitmap(R.drawable.spider_man_shadow), .510f, .970f)
    private val suit = SuitMaterial(hero.texture)
    private val mj = Figure(bitmap(R.drawable.mj_hd), bitmap(R.drawable.mj_shadow), .714f, .009f)
    private fun halo(color: Int) = RadialGradient(0f,0f,1f,intArrayOf(color,color and 0xffffff or 0x45000000,color and 0xffffff),floatArrayOf(0f,.47f,1f),Shader.TileMode.CLAMP)
    private val red = halo(0xffff1744.toInt())
    private val blue = halo(0xff00b0ff.toInt())
    private val violet = halo(0xffd946ef.toInt())
    private val sheen = LinearGradient(0f,0f,1f,.28f,intArrayOf(0,0x19c4e9ff,0x72ffffff,0x19ffe1dd,0),null,Shader.TileMode.CLAMP)
    private val metal = LinearGradient(-1f,0f,1f,0f,intArrayOf(0xffe85c76.toInt(),0xffebd7dc.toInt(),Color.WHITE,0xffc8ecff.toInt(),0xff619fee.toInt()),null,Shader.TileMode.MIRROR)
    private var last = 0L
    private var level = 0f
    private var night = 1f
    private var power = 1f
    private var broken = 0f
    private val start = SystemClock.uptimeMillis()
    private fun mix(a: Int,b: Int,t: Float) = Color.rgb(
        (Color.red(a)+(Color.red(b)-Color.red(a))*t).roundToInt(),
        (Color.green(a)+(Color.green(b)-Color.green(a))*t).roundToInt(),
        (Color.blue(a)+(Color.blue(b)-Color.blue(a))*t).roundToInt())
    private fun ink(color: Int, alpha: Float=1f) {
        paint.shader=null;paint.xfermode=null;paint.style=Paint.Style.FILL
        paint.color=color;paint.alpha=(255*alpha.coerceIn(0f,1f)).roundToInt()
    }
    private fun glow(c:Canvas,x:Float,y:Float,r:Float,shader:Shader,strength:Float) {
        ink(Color.WHITE,strength);c.save();c.translate(x,y);c.scale(r,r*1.12f)
        paint.shader=shader;c.drawCircle(0f,0f,1f,paint);c.restore();paint.shader=null
    }
    private fun figure(c:Canvas,f:Figure,x:Float,y:Float,h:Float,angle:Float,t:Float,unit:Float) {
        val w=h*f.texture.width/f.texture.height
        val l=-w*f.handX; val top=-h*f.handY
        c.save();c.translate(x,y);c.rotate(angle)
        val pad=h*36/(if(f===mj)545f else 694f)
        ink(Color.WHITE,.21f+.08f*night)
        rect.set(l-pad+w*.095f,top-pad+h*.047f,l+w+pad+w*.095f,top+h+pad+h*.047f)
        c.drawBitmap(f.shadow,null,rect,paint)
        rect.set(l,top,l+w,top+h)
        // Limit the off-screen compositing pass to the sprite bounds.
        val phase=(t%7.4f)/7.4f
        val shine=phase<.34f
        if(shine)c.saveLayer(rect,null)
        ink(Color.WHITE)
        if (f === hero && c.isHardwareAccelerated) {
            c.save();c.translate(l,top);c.scale(w/f.texture.width,h/f.texture.height)
            suit.shader.setFloatUniform("pixelsPerTexel", h*unit/f.texture.height)
            paint.shader=suit.shader
            c.drawRect(0f,0f,f.texture.width.toFloat(),f.texture.height.toFloat(),paint)
            paint.shader=null;c.restore()
        } else c.drawBitmap(f.texture,null,rect,paint)
        if(shine){
            matrix.setScale(w*.86f,h*.24f);matrix.postTranslate(l-w+phase/.34f*w*2.1f,top+h*.35f)
            sheen.setLocalMatrix(matrix);paint.shader=sheen;paint.xfermode=srcAtop;paint.alpha=105
            c.drawRect(rect,paint);paint.shader=null;paint.xfermode=null;c.restore()
        }
        c.restore()
    }
    private fun strand(c:Canvas,ax:Float,ay:Float,bx:Float,by:Float,bend:Float,color:Int,strength:Float){
        if(strength<=.002f)return
        path.reset();path.moveTo(ax,ay);path.quadTo((ax+bx)/2+bend,(ay+by)/2,bx,by)
        for(i in 0..2){
            ink(color,strength*(when(i){0->.065f;1->.18f;else->.89f}));paint.style=Paint.Style.STROKE
            paint.strokeCap=Paint.Cap.ROUND;paint.strokeWidth=when(i){0->8f;1->3.8f;else->1.15f};c.drawPath(path,paint)
        }
        paint.style=Paint.Style.FILL
    }
    fun draw(c:Canvas,state:RescueState,width:Int=c.width,height:Int=c.height,showHud:Boolean=true,rescue:Float=0f){
        if(width<=0||height<=0)return
        val now=SystemClock.uptimeMillis()
        val k=if(last==0L)1f else 1f-exp(-((now-last).coerceIn(0,100)).toFloat()/230f)
        last=now;val t=((now-start)%3600000L)/1000f
        level+=(state.level-level)*k;night+=((if(state.dark)1f else 0f)-night)*k
        power+=((if(state.charging)1f else 0f)-power)*k
        broken+=((if(!state.charging&&state.level<=15)1f else 0f)-broken)*k
        c.drawColor(mix(0xfff8fafc.toInt(),0xff020206.toInt(),night))
        val unit=min(width/360f,height/688f);val h=min(height/unit,830f)
        c.save();c.translate(width/2f,(height-h*unit)/2);c.scale(unit,unit)
        c.translate(1.8f*sin(t*.11f),2.1f*sin(t*.087f))
        val p=level/100f;val ease=p*p*(3-2*p)
        val wind=sin(t*.91f)*(2.4f-power*1.6f)
        val arc=sin(rescue*Math.PI.toFloat())
        val gap=h*((.255f*(1-ease)+.006f)*(1-rescue)+.075f*arc)
        val visibleBreak=broken*(1-rescue)
        val ax=(-15f*(1-ease)+wind)*(1-rescue)-18f*arc
        val bx=(13f*(1-ease)-wind*.62f)*(1-rescue)+10f*arc
        val center=h*(if(showHud).447f else .53f)
        val ay=center-gap*.50f-h*.077f*rescue+h*.018f*arc;val by=ay+gap
        val heroH=h*.315f;val mjH=h*.248f
        glow(c,ax,ay-heroH*.55f,112f,red,.13f+.38f*night)
        glow(c,bx,by+mjH*.43f,109f,blue,.14f+.33f*night)
        val fusion=((level-55f)/26f).coerceIn(0f,1f)
        if(fusion>0)glow(c,(ax+bx)/2,(ay+by)/2,48f+25f*fusion,violet,fusion*(.13f+.29f*night)*(.93f+.07f*sin(t*1.35f)))
        val bend=wind*1.8f+(1-power)*4f
        val cyan=mix(0xff236a88.toInt(),0xffa0edff.toInt(),night)
        strand(c,ax,ay,bx,by,bend,cyan,1-visibleBreak)
        if(visibleBreak>.002f){
            val split=sin(t*1.76f)*4.4f
            strand(c,ax,ay,ax+split-5,ay+gap*.37f,bend,0xffff3759.toInt(),visibleBreak)
            strand(c,bx,by,bx-split+7,by-gap*.35f,-bend,0xffff3759.toInt(),visibleBreak)
        }
        if(power>.001f && gap>6f)for(i in 0..2){
            val u=(t*.58f+i/3f)%1;val v=1-u
            val x=ax*v+bx*u+2*v*u*bend;val y=ay*v+by*u
            ink(cyan,power*.15f);c.drawCircle(x,y,3.9f,paint);ink(Color.WHITE,power*.9f);c.drawCircle(x,y,1.45f,paint)
        }
        figure(c,hero,ax,ay,heroH,-3f+wind*.57f-8f*arc+4f*rescue,t,unit)
        figure(c,mj,bx,by,mjH,2.6f-wind*.65f+7f*arc-5f*rescue,t+.9f,unit)
        if(!showHud){c.restore();return}
        val text="${level.roundToInt()}%";val baseline=h*.902f
        paint.typeface=display;paint.textSize=62f;paint.textAlign=Paint.Align.CENTER
        ink(mix(0xff8794a0.toInt(),0xff372e45.toInt(),night));c.drawText(text,0f,baseline+1.6f,paint)
        ink(Color.WHITE);matrix.setScale(63f,1f);matrix.postTranslate(32f*sin(t*.61f),0f);metal.setLocalMatrix(matrix)
        paint.shader=metal;c.drawText(text,0f,baseline,paint);paint.shader=null
        if(night<1f){ink(0xff233653.toInt(),(1-night)*.59f);c.drawText(text,0f,baseline,paint)}
        paint.typeface=weight;paint.textSize=10.2f;paint.textAlign=Paint.Align.LEFT
        val status=state.status;val tracking=1.65f;val tw=paint.measureText(status)+(status.length-1)*tracking
        var x=-tw/2;ink(mix(0xff414c60.toInt(),0xffc4c9d6.toInt(),night))
        for(ch in status){val str=ch.toString();c.drawText(str,x,baseline+19,paint);x+=paint.measureText(str)+tracking}
        c.restore()
    }
}
