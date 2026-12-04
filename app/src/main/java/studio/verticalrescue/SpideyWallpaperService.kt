package studio.verticalrescue

import android.app.KeyguardManager
import android.content.*
import android.os.PowerManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder

class SpideyWallpaperService:WallpaperService(){
    private val motion = RescueMotion()
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val lockEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when(intent.action) {
                Intent.ACTION_SCREEN_OFF -> motion.screenOff()
                Intent.ACTION_USER_PRESENT -> motion.userPresent()
            }
        }
    }
    override fun onCreate() {
        super.onCreate()
        registerReceiver(lockEvents, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }, Context.RECEIVER_NOT_EXPORTED)
    }
    override fun onDestroy() { unregisterReceiver(lockEvents); super.onDestroy() }
    override fun onCreateEngine():Engine=RescueEngine()
    private inner class RescueEngine:Engine(){
        private val handler=Handler(Looper.getMainLooper())
        private val renderer=SpideyNeonRenderer(this@SpideyWallpaperService)
        private val source=PowerSource(this@SpideyWallpaperService)
        private var offset=0
        private var visible=false
        private var surfaceReady=false
        private val frame=Runnable{drawFrame()}
        private fun drawFrame(){
            handler.removeCallbacks(frame)
            if(!surfaceReady || !surfaceHolder.surface.isValid)return
            val start=SystemClock.uptimeMillis()
            try {
                val canvas=surfaceHolder.lockHardwareCanvas()
                try {
                    // Launchers sometimes request a scrolling surface wider than the display.
                    val viewport=if(isPreview)canvas.width else minOf(canvas.width,desiredViewport())
                    canvas.save()
                    canvas.translate((-offset).coerceIn(0,canvas.width-viewport).toFloat(),0f)
                    val pose = if (!isPreview && visible && power.isInteractive)
                        motion.frame(start,keyguard.isKeyguardLocked) else 0f
                    renderer.draw(canvas,source.state,viewport,canvas.height,showHud=false,rescue=pose)
                    canvas.restore()
                } finally {surfaceHolder.unlockCanvasAndPost(canvas)}
            } catch (_:IllegalStateException){ /* Surface teardown can race a frame. */ }
            catch (_:IllegalArgumentException){ /* Invalidated surface. */ }
            if(visible && surfaceReady)handler.postAtTime(frame,start+33)
        }
        private fun desiredViewport()=resources.displayMetrics.widthPixels
        override fun onCreate(holder:SurfaceHolder){super.onCreate(holder);setOffsetNotificationsEnabled(true)}
        override fun onOffsetsChanged(xOffset:Float,yOffset:Float,xStep:Float,yStep:Float,xPixels:Int,yPixels:Int){offset=xPixels}
        override fun onVisibilityChanged(isVisible:Boolean){
            visible=isVisible
            if(isVisible){source.start();drawFrame()}else{handler.removeCallbacks(frame);source.stop()}
        }
        override fun onSurfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int){
            super.onSurfaceChanged(holder,format,width,height);surfaceReady=true;drawFrame()
        }
        override fun onSurfaceRedrawNeeded(holder:SurfaceHolder){drawFrame()}
        override fun onSurfaceDestroyed(holder:SurfaceHolder){surfaceReady=false;handler.removeCallbacks(frame);super.onSurfaceDestroyed(holder)}
        override fun onDestroy(){visible=false;surfaceReady=false;handler.removeCallbacks(frame);source.stop();super.onDestroy()}
    }
}

