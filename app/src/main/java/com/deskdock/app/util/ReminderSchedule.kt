package com.deskdock.app.util
import java.time.*
object ReminderSchedule {
    val repeats=listOf("once","daily","weekly","monthly","days")
    fun next(due:Long,after:Long,repeat:String,days:Int,anchor:Int,zone:ZoneId=ZoneId.systemDefault()):Long? {
        if(due<=0 || repeat=="once")return null
        val original=Instant.ofEpochMilli(due).atZone(zone)
        val current=Instant.ofEpochMilli(maxOf(due,after)).atZone(zone)
        val day=anchor.takeIf{it in 1..31} ?: original.dayOfMonth
        for(i in 0..370){
            val date=current.toLocalDate().plusDays(i.toLong())
            val valid=when(repeat){
                "daily"->true
                "weekly"->date.dayOfWeek==original.dayOfWeek
                "monthly"->date.dayOfMonth==minOf(day,date.lengthOfMonth())
                "days"->(days and (1 shl (date.dayOfWeek.value-1)))!=0
                else->false
            }
            if(valid){val stamp=date.atTime(original.toLocalTime()).atZone(zone).toInstant().toEpochMilli();if(stamp>maxOf(due,after))return stamp}
        }
        return null
    }
    fun matchesDay(due:Long,days:Int,zone:ZoneId=ZoneId.systemDefault())=(days and (1 shl (Instant.ofEpochMilli(due).atZone(zone).dayOfWeek.value-1)))!=0
}
