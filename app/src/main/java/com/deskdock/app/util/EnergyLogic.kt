package com.deskdock.app.util
import kotlin.math.*
object EnergyLogic{
    fun stage(temp:Float?,previous:Int,enabled:Boolean):Int{
        if(!enabled)return 0
        if(temp==null)return previous
        val target=when{temp>=45f->3;temp>=40f->2;temp>=35f->1;else->0}
        if(target>=previous)return target
        val threshold=when(previous){3->43f;2->38f;else->33f}
        return if(temp<=threshold)target else previous
    }
    fun brightness(lux:Float,min:Int,max:Int):Float{
        val lo=min.coerceIn(1,100);val hi=max.coerceIn(lo,100)
        return (lo+(hi-lo)*(ln(1.0+lux.coerceAtLeast(0f))/ln(1001.0)).coerceIn(0.0,1.0)).toFloat()/100f
    }
    fun cap(stage:Int)=when(stage){1->.45f;2->.25f;3->.10f;else->1f}
    fun remainingMinutes(start:Long,end:Long,first:Int,last:Int):Long?{
        val duration=end-start;val drop=first-last
        if(duration<15*60_000L || duration>48*3_600_000L || drop<3 || last !in 1..100)return null
        return (duration.toDouble()/60_000*last/drop).toLong().takeIf{it in 1..(7*24*60)}
    }
}
