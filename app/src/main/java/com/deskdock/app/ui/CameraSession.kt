package com.deskdock.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Bitmap
import android.view.TextureView
import android.view.ViewGroup
import android.view.ScaleGestureDetector
import android.view.MotionEvent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import com.deskdock.app.util.CameraAttempt
import com.deskdock.app.util.CameraPlaybackPlan
import java.util.concurrent.Executors

class CameraSession(context:Context,private val compact:Boolean=false,private val report:(String?)->Unit):FrameLayout(context){
    var onSnapshot:((Bitmap)->Unit)?=null
    var onStreamChange:(()->Unit)?=null
    var onPtz:(()->Unit)?=null
    var onExpand:(()->Unit)?=null
    var onNotice:((String)->Unit)?=null
    private var zoom=1f
    private val handler=Handler(Looper.getMainLooper())
    private val layout=VLCVideoLayout(context)
    private val status=TextView(context).apply{
        gravity=Gravity.CENTER;textSize=18f;setTextColor(Color.WHITE)
        setPadding(24,12,24,12);setBackgroundColor(Color.argb(220,16,22,30))
    }
    private fun button(title:String,action:()->Unit)=TextView(context).apply{
        text=title;textSize=13f;gravity=Gravity.CENTER;setTextColor(Color.WHITE)
        setPadding(12,8,12,8);setBackgroundColor(Color.argb(220,16,22,30));setOnClickListener{action()}
    }
    private val retryButton=button("Tentar novamente"){if(active)startAttempts()}
    private val audioButton=button("Som: desligado"){muted=!muted;applyVolume()}
    private val close=button("Fechar ×"){stopSession()}
    private val streamButton=button("Stream"){onStreamChange?.invoke()}
    private val snapshotButton=button("Foto"){val bitmap=snapshot();if(bitmap!=null)onSnapshot?.invoke(bitmap) else onNotice?.invoke("Vídeo ainda não disponível")}
    private val ptzButton=button("PTZ"){onPtz?.invoke()}
    private val zoomButton=button("Zoom 1×"){setZoom(1f)}
    private val detector=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){override fun onScale(d:ScaleGestureDetector):Boolean{setZoom((zoom*d.scaleFactor).coerceIn(1f,4f));return true}})
    private val controls=LinearLayout(context).apply{
        orientation=LinearLayout.HORIZONTAL;gravity=Gravity.END
        addView(retryButton);addView(streamButton);addView(snapshotButton);addView(ptzButton);addView(zoomButton);addView(audioButton);addView(close)
    }
    private var lib:LibVLC?=null
    private var player:MediaPlayer?=null
    private var generation=0
    private var index=0
    private var url=""
    private var seconds=30
    private var active=false
    private var test=false
    private var muted=true
    private var playing=false
    private var videoOut=false
    private var ready=false
    private var lastError=""
    private var finished:(()->Unit)?=null
    private val cleanup=Executors.newSingleThreadExecutor{r->Thread(r,"DeskDock-vlc-release").apply{isDaemon=true}}
    private val autoOff=Runnable{stopSession()}
    private val timeout=Runnable{failure(generation,"Tempo limite: nenhum vídeo recebido")}
    private val stall=Runnable{failure(generation,"Fluxo de vídeo interrompido")}
    init{
        setBackgroundColor(Color.BLACK);visibility=GONE;elevation=20f
        addView(layout,LayoutParams(-1,-1))
        addView(status,LayoutParams(-1,-2,Gravity.CENTER))
        val bar=android.widget.HorizontalScrollView(context).apply{isHorizontalScrollBarEnabled=false;addView(controls)}
        addView(bar,LayoutParams(-1,-2,Gravity.TOP or Gravity.END))
        bar.visibility=if(compact)GONE else VISIBLE
        if(compact)addView(View(context).apply{setOnClickListener{onExpand?.invoke()}},LayoutParams(-1,-1))
        else layout.setOnTouchListener{_,event->detector.onTouchEvent(event);true}
    }
    fun open(address:String,seconds:Int,test:Boolean=false,onClosed:(()->Unit)?=null){
        stopSession()
        this.url=address;this.seconds=seconds;this.test=test;finished=onClosed
        active=true;muted=true;setZoom(1f);streamButton.visibility=if(onStreamChange!=null)VISIBLE else GONE;ptzButton.visibility=if(onPtz!=null)VISIBLE else GONE;visibility=VISIBLE;startAttempts()
    }
    private fun setZoom(value:Float){zoom=value;layout.scaleX=value;layout.scaleY=value;zoomButton.text="Zoom "+String.format(java.util.Locale.US,"%.1f",value)+"×"}
    private fun texture(v:View):TextureView?{if(v is TextureView)return v;if(v is ViewGroup)for(i in 0 until v.childCount){texture(v.getChildAt(i))?.let{return it}};return null}
    fun snapshot():Bitmap?=if(ready)runCatching{texture(layout)?.takeIf{it.isAvailable && it.width>0 && it.height>0}?.bitmap}.getOrNull() else null
    fun changeStream(address:String){if(active && address!=url){url=address;startAttempts()}}
    private fun startAttempts(){
        handler.removeCallbacksAndMessages(null)
        index=0;lastError="";retryButton.visibility=GONE;connect()
    }
    private fun connect(){
        if(!active)return
        val mode=CameraPlaybackPlan.next(index).takeIf{!compact || index<2} ?: run{
            release();status.visibility=VISIBLE
            status.text=if(compact)"Vídeo indisponível" else "Não foi possível reproduzir a câmera.\n"+lastError+"\nConfira a mesma URL no VLC do celular."
            retryButton.visibility=VISIBLE;report("LibVLC · "+lastError);return
        }
        release()
        val g=++generation
        playing=false;videoOut=false;ready=false
        status.visibility=VISIBLE
        status.text=if(compact)"Conectando…" else "Conectando câmera · LibVLC\n"+mode.label+"\nTentativa "+(index+1)+"/"+CameraPlaybackPlan.attempts.size
        retryButton.visibility=GONE
        try{
            val options=arrayListOf("--network-caching=600","--no-video-title-show")
            if(mode.tcp)options.add("--rtsp-tcp")
            val engine=LibVLC(context.applicationContext,options);lib=engine
            val mp=MediaPlayer(engine);player=mp
            mp.attachViews(layout,null,false,true)
            mp.setEventListener{event->
                // Copy event data while the native event is still valid.
                val type=event.type
                val vout=if(type==MediaPlayer.Event.Vout)event.voutCount else 0
                val buffering=if(type==MediaPlayer.Event.Buffering)event.buffering else 100f
                handler.post{
                    if(!active || generation!=g)return@post
                    when(type){
                        MediaPlayer.Event.Playing->{playing=true;checkReady(g,mode)}
                        MediaPlayer.Event.Vout->{
                            videoOut=vout>0
                            if(videoOut)checkReady(g,mode)
                            else if(ready){handler.removeCallbacks(stall);handler.postDelayed(stall,CameraPlaybackPlan.stallTimeoutMs)}
                        }
                        MediaPlayer.Event.Buffering->{
                            if(ready){
                                // Live RTSP buffering events can occur while frames are displayed.
                                status.visibility=GONE
                            }else if(buffering<100f){
                                status.visibility=VISIBLE;status.text="Carregando vídeo…"
                            }
                        }
                        MediaPlayer.Event.EncounteredError->failure(g,"LibVLC retornou erro de reprodução · "+mode.label)
                        MediaPlayer.Event.EndReached->failure(g,"Fluxo encerrado · "+mode.label)
                    }
                }
            }
            val media=Media(engine,Uri.parse(url))
            try{
                media.setHWDecoderEnabled(mode.hardware,false)
                media.addOption(":network-caching=600")
                if(mode.tcp)media.addOption(":rtsp-tcp")
                media.addOption(":no-video-title-show")
                mp.media=media
            }finally{media.release()}
            applyVolume()
            handler.postDelayed(timeout,CameraPlaybackPlan.startupTimeoutMs)
            mp.play()
        }catch(e:Exception){failure(g,"Falha ao iniciar LibVLC · "+e.javaClass.simpleName)}
        catch(e:LinkageError){failure(g,"Biblioteca de vídeo incompatível · "+e.javaClass.simpleName)}
    }
    private fun checkReady(g:Int,mode:CameraAttempt){
        if(!active || generation!=g || !playing || !videoOut)return
        handler.removeCallbacks(timeout);handler.removeCallbacks(stall)
        status.visibility=GONE
        if(!ready){
            ready=true;report(null)
            if(!test)handler.postDelayed(autoOff,CameraPlaybackPlan.visibleMillis(seconds))
        }
    }
    private fun failure(g:Int,message:String){
        if(!active || g!=generation)return
        lastError=message;report(message)
        handler.removeCallbacks(timeout);handler.removeCallbacks(stall);handler.removeCallbacks(autoOff)
        ready=false
        val ticket=++generation
        release()
        status.visibility=VISIBLE;status.text=message+"\nTentando outro modo…"
        index++
        handler.postDelayed({if(active && generation==ticket)connect()},500)
    }
    private fun applyVolume(){
        runCatching{player?.setVolume(if(muted)0 else 100)}
        audioButton.text=if(muted)"Som: desligado" else "Som: ligado"
    }
    private fun release(){
        val mp=player;val engine=lib
        player=null;lib=null
        if(mp!=null){
            runCatching{mp.setEventListener(null)}
            runCatching{mp.detachViews()}
        }
        if(mp!=null || engine!=null)cleanup.execute{
            runCatching{mp?.stop()}
            runCatching{mp?.release()}
            runCatching{engine?.release()}
        }
    }
    fun stopSession(){
        active=false;generation++;handler.removeCallbacksAndMessages(null)
        release();url="";visibility=GONE
        val cb=finished;finished=null;cb?.invoke()
    }
    fun dispose(){stopSession();cleanup.shutdown()}
    fun isOpen()=active
}
