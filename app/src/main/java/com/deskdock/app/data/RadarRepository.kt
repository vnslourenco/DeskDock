package com.deskdock.app.data
import android.content.Context
import android.graphics.*
import android.net.http.HttpResponseCache
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.*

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
    fun latest(lat:Double,lon:Double,zoom:Int):Frame {
        runCatching { if(HttpResponseCache.getInstalled()==null) HttpResponseCache.install(File(context.cacheDir,"radar_http"),16L*1024*1024) }
        val data=json("https://api.rainviewer.com/public/weather-maps.json")
        val frames=data.getJSONObject("radar").getJSONArray("past")
        check(frames.length()>0)
        val frame=frames.getJSONObject(frames.length()-1)
        val host=data.getString("host"); check(host.startsWith("https://"))
        val path=frame.getString("path");check(path.startsWith("/"))
        val n=2.0.pow(zoom).toInt()
        val x=((lon+180)/360*n).coerceIn(0.0,n-0.00001)
        val r=Math.toRadians(lat.coerceIn(-85.0,85.0))
        val y=((1-ln(tan(r)+1/cos(r))/Math.PI)/2*n).coerceIn(0.0,n-0.00001)
        val left=floor(x-0.5).toInt(); val top=floor(y-0.5).toInt()
        val out=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(out);canvas.drawColor(Color.rgb(32,40,47))
        val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        try {
            for(dy in 0..1) for(dx in 0..1) {
                val tx=Math.floorMod(left+dx,n);val ty=top+dy
                if(ty !in 0 until n) continue
                val rect=Rect(dx*256,dy*256,(dx+1)*256,(dy+1)*256)
                val bg=tile("https://tile.openstreetmap.org/$zoom/$tx/$ty.png")
                try{canvas.drawBitmap(bg,null,rect,paint)}finally{bg.recycle()}
                val radar=tile("$host$path/256/$zoom/$tx/$ty/2/1_1.png")
                try{canvas.drawBitmap(radar,null,rect,paint)}finally{radar.recycle()}
            }
            val px=((x-left)*256).toFloat();val py=((y-top)*256).toFloat()
            paint.color=Color.WHITE;canvas.drawCircle(px,py,8f,paint);paint.color=Color.rgb(32,100,200);canvas.drawCircle(px,py,5f,paint)
            HttpResponseCache.getInstalled()?.flush()
            return Frame(out,frame.getLong("time")*1000)
        } catch(e:Exception){out.recycle();throw e}
    }
}
