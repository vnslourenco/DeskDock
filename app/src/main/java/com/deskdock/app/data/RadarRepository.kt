package com.deskdock.app.data
import android.content.Context
import android.graphics.*
import android.net.http.HttpResponseCache
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*
import com.deskdock.app.util.RadarViewport
import com.deskdock.app.util.RadarFreshness

class RadarRepository(private val context:Context) {
    data class Frame(val bitmap:Bitmap,val time:Long)
    private fun connection(url:String,metadata:Boolean=false):HttpURLConnection=(URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout=8000;readTimeout=8000;useCaches=!metadata
        if(metadata){setRequestProperty("Cache-Control","no-cache, no-store, max-age=0");setRequestProperty("Pragma","no-cache")}
        setRequestProperty("User-Agent","DeskDock/3.14.0 (https://github.com/vnslourenco/DeskDock)")
    }
    private fun json(url:String):JSONObject {
        // Parâmetro anti-cache: um cache intermediário já devolveu catálogo de dois dias atrás.
        val c=connection(url+(if(url.contains("?"))"&" else "?")+"_="+System.currentTimeMillis()/1000L,true)
        return try {check(c.responseCode in 200..299);JSONObject(c.inputStream.bufferedReader().use{it.readText()})}finally{c.disconnect()}
    }
    private fun tile(url:String):Bitmap {
        val c=connection(url)
        return try{check(c.responseCode in 200..299);c.inputStream.use{BitmapFactory.decodeStream(it) ?: error("Tile inválido")}}finally{c.disconnect()}
    }
    fun latest(zoom:Int,aspect:Double=2.0):Frame=frames(zoom,aspect,false).single()
    fun frames(zoom:Int,aspect:Double=2.0,forecast:Boolean=true):List<Frame> {
        runCatching { if(HttpResponseCache.getInstalled()==null) HttpResponseCache.install(File(context.cacheDir,"radar_http"),16L*1024*1024) }
        val data=json(if(forecast)"https://api.librewxr.net/public/weather-maps.json" else "https://api.rainviewer.com/public/weather-maps.json")
        val frames=data.getJSONObject("radar").optJSONArray(if(forecast)"nowcast" else "past") ?: error("Fonte sem imagens disponíveis")
        val byTime=(0 until frames.length()).map{frames.getJSONObject(it)}.associateBy{it.getLong("time")}
        val now=System.currentTimeMillis()/1000L
        val times=if(forecast)RadarFreshness.future(byTime.keys.toList(),now) else RadarFreshness.select(byTime.keys.toList(),false,now)
        val selected=times.map{byTime.getValue(it)}
        check(selected.isNotEmpty()){if(forecast)"Nenhuma previsão futura disponível" else "Nenhuma imagem observada válida"}
        val host=data.getString("host").trimEnd('/')
        check(host==(if(forecast)"https://api.librewxr.net" else "https://tilecache.rainviewer.com"))
        
        val view=RadarViewport.view(zoom,aspect)
        val out=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(out);canvas.drawColor(Color.rgb(32,40,47))
        val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun layer(z:Int,radar:Boolean,path:String="",target:Canvas=canvas){
            val factor=1 shl (zoom-z);val n=1 shl z
            val size=256*factor
            for(y in RadarViewport.tileRange(view.top,view.height,factor))for(x in RadarViewport.tileRange(view.left,view.width,factor)){
                if(Thread.currentThread().isInterrupted)throw InterruptedException()
                if(y !in 0 until n)continue
                val tx=Math.floorMod(x,n)
                val image=tile(if(radar)"$host$path/512/$z/$tx/$y/2/1_1.png" else "https://tile.openstreetmap.org/$z/$tx/$y.png")
                val left=(x*size-view.left).toFloat();val top=(y*size-view.top).toFloat()
                try{target.drawBitmap(image,null,RectF(left,top,left+size,top+size),paint)}finally{image.recycle()}
            }
        }
        val result=mutableListOf<Frame>()
        try{
            layer(zoom,false)
            selected.forEach{frame->
                val path=frame.getString("path");check(path.startsWith("/") && !path.startsWith("//") && !path.contains("..") && !path.contains("?") && !path.contains("#"))
                val bitmap=out.copy(Bitmap.Config.ARGB_8888,true) ?: error("Memória insuficiente")
                try{
                    val target=Canvas(bitmap);layer(minOf(zoom,if(forecast)9 else RadarViewport.MAX_RADAR),true,path,target)
                    paint.color=Color.WHITE;target.drawCircle(view.width/2f,view.height/2f,8f,paint)
                    paint.color=Color.rgb(32,100,200);target.drawCircle(view.width/2f,view.height/2f,5f,paint)
                    result.add(Frame(bitmap,frame.getLong("time")*1000))
                }catch(e:Exception){bitmap.recycle();throw e}
            }
            HttpResponseCache.getInstalled()?.flush()
            return result
        }catch(e:Exception){result.forEach{it.bitmap.recycle()};throw e}finally{out.recycle()}
    }
}
