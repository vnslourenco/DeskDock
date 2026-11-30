package com.deskdock.app.util

enum class CameraAttempt(val label:String,val tcp:Boolean,val hardware:Boolean){
    TCP_HW("TCP · decodificação por hardware",true,true),
    UDP_HW("UDP · decodificação por hardware",false,true),
    TCP_SW("TCP · decodificação por software",true,false),
    UDP_SW("UDP · decodificação por software",false,false)
}
object CameraPlaybackPlan {
    val attempts=CameraAttempt.entries.toList()
    const val startupTimeoutMs=15_000L
    const val stallTimeoutMs=15_000L
    fun next(index:Int):CameraAttempt?=attempts.getOrNull(index)
    fun visibleMillis(seconds:Int)=seconds.coerceIn(10,300)*1000L
}
