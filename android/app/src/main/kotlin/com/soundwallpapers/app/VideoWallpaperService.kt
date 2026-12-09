package com.soundwallpapers.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class VideoWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = VideoEngine()
    inner class VideoEngine : Engine() {
        private val thread=HandlerThread("WallpaperVideo").apply{start()}
        private val worker=Handler(thread.looper)
        private var player:MediaPlayer?=null
        private var gl:VideoGl?=null
        private var surface:Surface?=null
        private var ready=false
        private var visible=false
        private var preview=false
        private var selected:VideoSelection?=null
        private var position=0
        private var width=0
        private var height=0
        private var registered=false
        private var directFallback=false
        private val prefsListener=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
            if(key==null||key.endsWith("file")||key.startsWith("active_")||key.startsWith("pending_"))worker.post{update()}
        }
        private val screenReceiver=object:BroadcastReceiver(){
            override fun onReceive(context:Context?,intent:Intent?){
                worker.post{if(intent?.action==Intent.ACTION_SCREEN_OFF)release() else update()}
            }
        }
        override fun onCreate(holder:SurfaceHolder){
            super.onCreate(holder)
            preview=isPreview
            WallpaperSelection.prefs(this@VideoWallpaperService).registerOnSharedPreferenceChangeListener(prefsListener)
            val filter=IntentFilter().apply{
                addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_CONFIGURATION_CHANGED)
            }
            if(Build.VERSION.SDK_INT>=33)registerReceiver(screenReceiver,filter,Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver,filter)
            registered=true
        }
        private fun interactive()=getSystemService(PowerManager::class.java).isInteractive
        private fun update(){
            if(!visible||!interactive()||surface?.isValid!=true){release();return}
            val next=WallpaperSelection.get(this@VideoWallpaperService,preview)
            if(next!=selected){release();position=0;selected=next;directFallback=false}
            if(next==null)return
            if(player==null)prepare(next)
            val p=player?:return
            if(!ready)return
            try{if(!p.isPlaying)p.start();draw(false)}catch(e:Exception){Log.w("WallpaperVideo","Playback update failed",e);release()}
        }
        private fun prepare(selection:VideoSelection){
            val output=surface?:return
            val p=MediaPlayer()
            player=p
            try{
                if(!directFallback){
                    try{gl=VideoGl(output,worker){draw(true)}}catch(e:Exception){
                        Log.w("WallpaperVideo","OpenGL unavailable, using direct video",e);directFallback=true
                    }
                }
                p.setDataSource(selection.file.absolutePath)
                p.setSurface(gl?.surface?:output)
                p.isLooping=true;p.setVolume(0f,0f)
                p.setOnVideoSizeChangedListener{mp,w,h->if(player===mp){width=w;height=h}}
                p.setOnPreparedListener{mp->
                    if(player===mp){
                        ready=true;width=mp.videoWidth;height=mp.videoHeight
                        try{
                            if(gl==null)mp.setVideoScalingMode(if(selection.settings.fit)MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT else MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING)
                            if(position>0&&position<mp.duration)mp.seekTo(position)
                            if(visible&&interactive()){
                                mp.start()
                                try{mp.playbackParams=mp.playbackParams.setSpeed(selection.settings.speed)}
                                catch(e:Exception){Log.w("WallpaperVideo","Speed unsupported",e)}
                            }else release()
                        }catch(e:Exception){Log.w("WallpaperVideo","Preparation failed",e);release()}
                    }
                }
                p.setOnErrorListener{mp,_,_->if(player===mp)release();true}
                p.prepareAsync()
            }catch(e:Exception){Log.w("WallpaperVideo","Video could not open",e);release()}
        }
        private fun draw(newFrame:Boolean){
            if(!visible||!interactive())return
            val settings=selected?.settings?:return
            val night=(resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES
            val dim=settings.brightness*(if(settings.darkDim&&night)0.75f else 1f)
            try{gl?.draw(width,height,settings,dim,newFrame)}catch(e:Exception){
                Log.w("WallpaperVideo","Renderer failed, using direct video",e)
                release();directFallback=true
                worker.post{update()}
            }
        }
        private fun release(){
            val old=player;player=null
            if(ready&&old!=null)try{position=old.currentPosition}catch(_:Exception){}
            ready=false
            try{old?.release()}catch(_:Exception){}
            try{gl?.close()}catch(_:Exception){}
            gl=null
        }
        override fun onSurfaceCreated(holder:SurfaceHolder){
            super.onSurfaceCreated(holder)
            val current=holder.surface
            worker.post{if(surface!==current){release();surface=current};update()}
        }
        override fun onSurfaceChanged(holder:SurfaceHolder,format:Int,width:Int,height:Int){
            super.onSurfaceChanged(holder,format,width,height)
            val current=holder.surface
            worker.post{if(surface!==current){release();surface=current};update()}
        }
        override fun onVisibilityChanged(isVisible:Boolean){
            super.onVisibilityChanged(isVisible)
            worker.post{visible=isVisible;update()}
        }
        private fun stopSurface(final:Boolean){
            val done=CountDownLatch(1)
            worker.post{try{surface=null;release()}finally{done.countDown()}}
            try{done.await(1500,TimeUnit.MILLISECONDS)}catch(_:InterruptedException){Thread.currentThread().interrupt()}
            if(final)thread.quitSafely()
        }
        override fun onSurfaceDestroyed(holder:SurfaceHolder){
            stopSurface(false);super.onSurfaceDestroyed(holder)
        }
        override fun onDestroy(){
            WallpaperSelection.prefs(this@VideoWallpaperService).unregisterOnSharedPreferenceChangeListener(prefsListener)
            if(registered){unregisterReceiver(screenReceiver);registered=false}
            stopSurface(true);super.onDestroy()
        }
    }
}
