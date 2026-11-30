package com.deskdock.app.util

import java.time.*

object WorkSchedule {
    data class Holiday(val date: LocalDate,val name: String)
    fun easter(year: Int): LocalDate {
        val a=year%19; val b=year/100; val c=year%100; val d=b/4; val e=b%4
        val f=(b+8)/25; val g=(b-f+1)/3; val h=(19*a+b-d-g+15)%30
        val i=c/4; val k=c%4; val l=(32+2*e+2*i-h-k)%7; val m=(a+11*h+22*l)/451
        val n=h+l-7*m+114
        return LocalDate.of(year,n/31,n%31+1)
    }
    fun holidays(year:Int,sp:Boolean=false): List<Holiday> {
        fun fixed(month:Int,day:Int,name:String)=Holiday(LocalDate.of(year,month,day),name)
        return (listOf(fixed(1,1,"Confraternização Universal"),Holiday(easter(year).minusDays(2),"Paixão de Cristo"),
            fixed(4,21,"Tiradentes"),fixed(5,1,"Dia do Trabalho"),fixed(9,7,"Independência"),
            fixed(10,12,"Nossa Senhora Aparecida"),fixed(11,2,"Finados"),fixed(11,15,"Proclamação da República"),
            fixed(11,20,"Consciência Negra"),fixed(12,25,"Natal")) +
            if(sp) listOf(fixed(1,25,"Aniversário de São Paulo (município)"),fixed(7,9,"Revolução Constitucionalista (SP)"),
                Holiday(easter(year).plusDays(60),"Corpus Christi (município de São Paulo)")) else emptyList()).sortedBy{it.date}
    }
    fun holiday(date:LocalDate,sp:Boolean)=holidays(date.year,sp).firstOrNull{it.date==date}
    fun allowed(date:LocalDate,weekendsOff:Boolean,holidaysOff:Boolean,sp:Boolean):Boolean =
        (!weekendsOff || date.dayOfWeek !in listOf(DayOfWeek.SATURDAY,DayOfWeek.SUNDAY)) &&
        (!holidaysOff || holiday(date,sp)==null)
    fun working(now:ZonedDateTime,start:Int,end:Int,weekendsOff:Boolean,holidaysOff:Boolean,sp:Boolean):Boolean {
        if(!Agenda.workTime(now.hour,start,end)) return false
        val day=if(start>end && now.hour<end) now.toLocalDate().minusDays(1) else now.toLocalDate()
        return allowed(day,weekendsOff,holidaysOff,sp)
    }
    fun nextStart(now:ZonedDateTime,start:Int,end:Int,weekendsOff:Boolean,holidaysOff:Boolean,sp:Boolean):ZonedDateTime? {
        for(i in 0..370) {
            val date=now.toLocalDate().plusDays(i.toLong())
            val candidate=date.atTime(if(start==end) 0 else start,0).atZone(now.zone)
            if(candidate.isAfter(now) && allowed(date,weekendsOff,holidaysOff,sp)) return candidate
        }
        return null
    }
}
