package com.deskdock.app.util
import kotlin.math.*
object RadarViewport {
    const val LAT=-23.5505
    const val LON=-46.6333
    const val PIRITUBA_LAT=-23.4809
    const val PIRITUBA_LON=-46.7261
    const val LOCAL=11
    const val REGION=10
    const val MAX_RADAR=7
    data class Viewport(val x:Double,val y:Double,val zoom:Int,val lat:Double,val width:Int=768,val height:Int=448){
        val left get()=x-width/2.0
        val top get()=y-height/2.0
        val km get()=width*40075.016*cos(Math.toRadians(lat))/(256*2.0.pow(zoom))
    }
    fun view(zoom:Int,aspect:Double=2.0):Viewport{
        require(zoom in 7..11)
        val latitude=if(zoom==LOCAL)PIRITUBA_LAT else LAT
        val longitude=if(zoom==LOCAL)PIRITUBA_LON else LON
        val n=256*2.0.pow(zoom);val lat=Math.toRadians(latitude)
        val ratio=aspect.takeIf{it.isFinite()}?.coerceIn(1.0,4.0) ?: 2.0
        return Viewport((longitude+180)/360*n,(1-ln(tan(lat)+1/cos(lat))/Math.PI)/2*n,zoom,latitude,768,(768/ratio).roundToInt())
    }
    fun tileRange(origin:Double,side:Int,scale:Int)=floor(origin/(256*scale)).toInt()..floor((origin+side-0.001)/(256*scale)).toInt()
}
