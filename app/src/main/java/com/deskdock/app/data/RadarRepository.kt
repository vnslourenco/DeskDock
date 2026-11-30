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

class RadarRepository(private val context:Context) {
    data class Frame(val bitmap:Bitmap,val time:Long)
    private fun connection(url:String):HttpURLConnection=(URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout=8000;readTimeout=8000;useCaches=true
        setRequestProperty("User-Agent","DeskDock/3.5 (https://github.com/vnslourenco/DeskDock)")
    }
    private fun json(url:String):JSONObject {
        val c=connection(url)
        return try {check(c.responseCode in 200..299);JSONObject(c.inputStream.bufferedReader().use{it.readText()})}finally{c.disconnect()}
    }
    private fun tile(url:String):Bitmap {
        val c=connection(url)
        return try{check(c.responseCode in 200..299);c.inputStream.use{BitmapFactory.decodeStream(it) ?: error("Tile inválido")}}finally{c.disconnect()}
    }
    fun latest(zoom:Int,aspect:Double=2.0):Frame {
        runCatching { if(HttpResponseCache.getInstalled()==null) HttpResponseCache.install(File(context.cacheDir,"radar_http"),16L*1024*1024) }
        val data=json("https://api.rainviewer.com/public/weather-maps.json")
        val frames=data.getJSONObject("radar").getJSONArray("past")
        check(frames.length()>0)
        val frame=frames.getJSONObject(frames.length()-1)
        val host=data.getString("host");check(URL(host).protocol=="https" && URL(host).host=="tilecache.rainviewer.com")
        val path=frame.getString("path");check(path.startsWith("/"))
        val view=RadarViewport.view(zoom,aspect)
        val out=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(out);canvas.drawColor(Color.rgb(32,40,47))
        val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun layer(z:Int,radar:Boolean){
            val factor=1 shl (zoom-z);val n=1 shl z
            val size=256*factor
            for(y in RadarViewport.tileRange(view.top,view.height,factor))for(x in RadarViewport.tileRange(view.left,view.width,factor)){
                if(Thread.currentThread().isInterrupted)throw InterruptedException()
                if(y !in 0 until n)continue
                val tx=Math.floorMod(x,n)
                val image=tile(if(radar)"$host$path/512/$z/$tx/$y/2/1_1.png" else "https://tile.openstreetmap.org/$z/$tx/$y.png")
                val left=(x*size-view.left).toFloat();val top=(y*size-view.top).toFloat()
                try{canvas.drawBitmap(image,null,RectF(left,top,left+size,top+size),paint)}finally{image.recycle()}
            }
        }
        try {
            layer(zoom,false)
            layer(minOf(zoom,RadarViewport.MAX_RADAR),true)
            paint.color=Color.WHITE;canvas.drawCircle(view.width/2f,view.height/2f,8f,paint)
            paint.color=Color.rgb(32,100,200);canvas.drawCircle(view.width/2f,view.height/2f,5f,paint)
            HttpResponseCache.getInstalled()?.flush()
            return Frame(out,frame.getLong("time")*1000)
        }catch(e:Exception){out.recycle();throw e}
    }
}
