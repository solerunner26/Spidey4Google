package studio.verticalrescue

import android.service.dreams.DreamService

class SpideyDreamService:DreamService(){
    private lateinit var source:PowerSource
    private lateinit var scene:RescueView
    override fun onAttachedToWindow(){
        super.onAttachedToWindow()
        isInteractive=false;isFullscreen=true;isScreenBright=false
        source=PowerSource(this);scene=RescueView(this){source.state};setContentView(scene)
    }
    override fun onDreamingStarted(){super.onDreamingStarted();source.start();scene.active=true}
    override fun onDreamingStopped(){scene.active=false;source.stop();super.onDreamingStopped()}
    override fun onDetachedFromWindow(){if(::source.isInitialized)source.stop();super.onDetachedFromWindow()}
}
