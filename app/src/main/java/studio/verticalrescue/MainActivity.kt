package studio.verticalrescue

import android.app.Activity
import android.app.WallpaperManager
import android.content.*
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.*
import android.widget.*
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private lateinit var source: PowerSource
    private lateinit var preview: RescueView
    private var level = 72
    private var charging = true
    private var dark = true
    private val ink get() = if(dark) 0xfff0f1fa.toInt() else 0xff192335.toInt()
    private val muted get() = if(dark) 0xffb2b6c9.toInt() else 0xff505e75.toInt()
    private val panel get() = if(dark) 0xff14151d.toInt() else 0xffeef1f5.toInt()
    private val edge get() = if(dark) 0xff353744.toInt() else 0xffc9ceda.toInt()
    private val accent get() = if(dark) 0xffc4d7ff.toInt() else 0xff324f82.toInt()
    private fun dp(v:Int)=(v*resources.displayMetrics.density).roundToInt()
    private fun bg(color:Int,r:Int,stroke:Int?=null)=GradientDrawable().apply{
        setColor(color);cornerRadius=dp(r).toFloat();if(stroke!=null)setStroke(dp(1),stroke)
    }
    private fun label(value:String,size:Int,color:Int=ink,medium:Boolean=false)=TextView(this).apply{
        text=value;textSize=size.toFloat();setTextColor(color);includeFontPadding=false
        typeface=Typeface.create(if(medium)"sans-serif-medium" else "sans-serif",Typeface.NORMAL)
        gravity=Gravity.CENTER_VERTICAL
    }
    private fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun row()=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
    private fun space(n:Int)=Space(this).apply{minimumHeight=dp(n);minimumWidth=dp(n)}
    private fun button(value:String,primary:Boolean=false,action:()->Unit)=Button(this).apply{
        text=value;isAllCaps=false;textSize=14f;setPadding(dp(6),0,dp(6),0)
        stateListAnimator=null;minWidth=0;minimumWidth=0
        setTextColor(if(primary && dark)0xff13223c.toInt() else if(primary)Color.WHITE else ink)
        background=bg(if(primary)accent else panel,14,if(primary)null else edge)
        setOnClickListener{action()}
    }
    private fun equal(group:LinearLayout,v:View,h:Int){group.addView(v,LinearLayout.LayoutParams(0,dp(h),1f))}
    override fun onCreate(saved:Bundle?){
        super.onCreate(saved);source=PowerSource(this);source.start()
        val battery=source.state;source.stop()
        level=saved?.getInt("level")?:battery.level
        charging=saved?.getBoolean("charging")?:battery.charging;dark=source.dark
        layout()
    }
    private fun launch(intent:Intent,fallback:Intent?=null){
        try{startActivity(intent)}catch(_:ActivityNotFoundException){
            if(fallback!=null)launch(fallback) else Toast.makeText(this,"This settings panel is unavailable on your device.",Toast.LENGTH_LONG).show()
        }
    }
    private fun layout(){
        if(::preview.isInitialized){preview.active=false;(preview.parent as? ViewGroup)?.removeView(preview)}
        val wide=resources.configuration.screenWidthDp>resources.configuration.screenHeightDp
        val root=LinearLayout(this).apply{
            orientation=if(wide)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setBackgroundColor(if(dark)0xff090a10.toInt() else 0xfffcfcfe.toInt())
        }
        root.setOnApplyWindowInsetsListener{v,insets->
            val bars=insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            v.setPadding(bars.left+dp(16),bars.top+dp(8),bars.right+dp(16),bars.bottom+dp(8));insets
        }
        val sceneColumn=column();root.addView(sceneColumn,if(wide)LinearLayout.LayoutParams(0,-1,1f) else LinearLayout.LayoutParams(-1,0,1f))
        val head=row()
        head.addView(ImageView(this).apply{setImageResource(R.drawable.ic_rescue);background=bg(0xff10121f.toInt(),9);clipToOutline=true},dp(34),dp(34))
        head.addView(space(10));head.addView(label("Vertical Rescue",23,ink,true),LinearLayout.LayoutParams(0,-2,1f))
        head.addView(label("GEMINI NEON",10,muted,true).apply{letterSpacing=.12f})
        sceneColumn.addView(head,-1,dp(48));sceneColumn.addView(space(6))
        val frame=FrameLayout(this).apply{background=bg(if(dark)0xff020206.toInt() else 0xfff8fafc.toInt(),20);clipToOutline=true;foreground=bg(Color.TRANSPARENT,20,edge)}
        if(!::preview.isInitialized)preview=RescueView(this){RescueState(level,charging,dark)}.apply{contentDescription="Aerial rescue preview";importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES}
        frame.addView(preview);sceneColumn.addView(frame,LinearLayout.LayoutParams(-1,0,1f))
        val controls=column()
        val scroll=ScrollView(this).apply{isVerticalScrollBarEnabled=false;addView(controls)}
        if(wide){root.addView(space(16));root.addView(scroll,LinearLayout.LayoutParams(0,-1,1f))}
        else{
            val available=resources.configuration.screenHeightDp
            root.addView(scroll,LinearLayout.LayoutParams(-1,if(available<660)dp((available*.42f).toInt()) else -2))
        }
        controls.addView(space(12))
        val card=column().apply{background=bg(panel,18,edge);setPadding(dp(14),dp(11),dp(14),dp(10))}
        controls.addView(card)
        val batteryRow=row();batteryRow.addView(label("Preview battery",14,ink,true),LinearLayout.LayoutParams(0,-2,1f))
        val value=label("$level%",14,accent,true);batteryRow.addView(value);card.addView(batteryRow)
        val bar=SeekBar(this).apply{
            max=100;progress=level;contentDescription="Simulated battery level"
            progressTintList=ColorStateList.valueOf(accent);thumbTintList=ColorStateList.valueOf(accent)
            progressBackgroundTintList=ColorStateList.valueOf(edge)
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(s:SeekBar,p:Int,user:Boolean){level=p;value.text="$p%";preview.contentDescription="Aerial rescue, $p percent, "+RescueState(p,charging,dark).status}
                override fun onStartTrackingTouch(s:SeekBar){}
                override fun onStopTrackingTouch(s:SeekBar){}
            })
        }
        card.addView(bar,-1,dp(44))
        val choices=row();card.addView(choices)
        val power=button(if(charging)"Charging" else "Unplugged"){}
        fun powerLabel(){power.text=if(charging)"Charging" else "Unplugged";power.contentDescription="Simulated power: "+power.text+". Tap to switch.";power.isSelected=charging}
        powerLabel();power.setOnClickListener{charging=!charging;powerLabel();preview.invalidate()}
        equal(choices,power,48);choices.addView(space(8))
        val mode=button(if(dark)"Dark theme" else "Light theme"){dark=!dark;source.setDark(dark);layout()}
        mode.contentDescription="Appearance: "+mode.text+". Tap to switch.";equal(choices,mode,48)
        controls.addView(space(10))
        val setup=row();controls.addView(setup)
        equal(setup,button("Set wallpaper",true){
            launch(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,ComponentName(this,SpideyWallpaperService::class.java)),Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
        },48);setup.addView(space(8))
        equal(setup,button("Screen saver setup"){launch(Intent(Settings.ACTION_DREAM_SETTINGS),Intent(Settings.ACTION_DISPLAY_SETTINGS))},48)
        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(if(dark)0 else WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        root.requestApplyInsets();preview.active=true
    }
    override fun onResume(){super.onResume();if(::preview.isInitialized)preview.active=true}
    override fun onPause(){preview.active=false;super.onPause()}
    override fun onSaveInstanceState(out:Bundle){super.onSaveInstanceState(out);out.putInt("level",level);out.putBoolean("charging",charging)}
}
