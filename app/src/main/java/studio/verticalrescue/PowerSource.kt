package studio.verticalrescue

import android.content.*
import android.content.res.Configuration
import android.os.BatteryManager
import android.view.View
import android.graphics.Canvas

internal class PowerSource(private val context: Context) {
    private val prefs=context.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    private var level=0
    private var plugged=false
    private var started=false
    val dark: Boolean get() = prefs.getBoolean("dark", (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES)
    val state: RescueState get() = RescueState(level,plugged,dark)
    fun setDark(value:Boolean){ prefs.edit().putBoolean("dark",value).apply() }
    private fun read(intent:Intent?) {
        if(intent==null)return
        val scale=intent.getIntExtra(BatteryManager.EXTRA_SCALE,100).coerceAtLeast(1)
        level=(intent.getIntExtra(BatteryManager.EXTRA_LEVEL,0)*100/scale).coerceIn(0,100)
        plugged=intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,0)!=0
    }
    private val receiver=object:BroadcastReceiver(){override fun onReceive(c:Context?,intent:Intent?){read(intent)}}
    fun start(){if(!started){read(context.registerReceiver(receiver,IntentFilter(Intent.ACTION_BATTERY_CHANGED),Context.RECEIVER_NOT_EXPORTED));started=true}}
    fun stop(){if(started){context.unregisterReceiver(receiver);started=false}}
}

internal class RescueView(context:Context,private val model:()->RescueState):View(context){
    private val renderer=SpideyNeonRenderer(context)
    var active=false
        set(value){field=value;if(value)invalidate()}
    override fun onDraw(canvas:Canvas){
        renderer.draw(canvas,model())
        if(active && isShown && windowVisibility==VISIBLE)postInvalidateOnAnimation()
    }
    override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);if(visibility==VISIBLE)invalidate()}
}
