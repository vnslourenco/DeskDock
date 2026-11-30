package com.deskdock.app.util
import kotlin.math.*

object RadarViewport {
    const val LAT=-23.5505
    const val LON=-46.6333
    const val LOCAL=11
    const val REGION=9
    const val MAX_RADAR=7
    data class Viewport(val x:Double,val y:Double,val zoom:Int,val width:Int=1024,val height:Int=512){
        val left get()=x-width/2.0
        val top get()=y-height/2.0
        val km get()=width*40075.016*cos(Math.toRadians(LAT))/(256*2.0.pow(zoom))
    }
    fun view(zoom:Int,aspect:Double=2.0):Viewport{
        require(zoom in 7..11)
        val n=256*2.0.pow(zoom)
        val lat=Math.toRadians(LAT)
        val ratio=aspect.takeIf{it.isFinite()}?.coerceIn(1.0,4.0) ?: 2.0
        return Viewport((LON+180)/360*n,(1-ln(tan(lat)+1/cos(lat))/Math.PI)/2*n,zoom,1024,(1024/ratio).roundToInt())
    }
    fun tileRange(origin:Double,side:Int,scale:Int)=floor(origin/(256*scale)).toInt()..floor((origin+side-0.001)/(256*scale)).toInt()
}
