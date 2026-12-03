package com.deskdock.app.util
import java.time.*
import com.deskdock.app.model.CalendarEvent

object ProductivityLogic {
    val groups=listOf(
        setOf(DockModule.CLOCK,DockModule.WEATHER,DockModule.FORECAST,DockModule.AGENDA,DockModule.FX,DockModule.WORK),
        setOf(DockModule.CLOCK,DockModule.WORLD,DockModule.NOTES,DockModule.TIMER,DockModule.WORK,DockModule.TASKS,DockModule.WEEK,DockModule.HYDRATION),
        setOf(DockModule.CLOCK,DockModule.NETWORK),
        setOf(DockModule.CLOCK,DockModule.RSS,DockModule.FOOTBALL)
    )
    val names=listOf("Principal","Produtividade","Rede","Notícias e futebol")
    const val DEFAULT_ZONES="America/Sao_Paulo\nEurope/Moscow"
    const val DEFAULT_START=8
    const val DEFAULT_END=17
    const val DEFAULT_WEEKENDS_OFF=true
    const val DEFAULT_RSS="https://g1.globo.com/rss/g1/sp/sao-paulo/\nhttps://g1.globo.com/rss/g1/mundo/\nhttps://pox.globo.com/rss/ge/"
    const val DEFAULT_INFO=true
    fun weekend(now:ZonedDateTime)=now.dayOfWeek in listOf(DayOfWeek.SATURDAY,DayOfWeek.SUNDAY)
    fun city(id:String)=when(id){"America/Sao_Paulo"->"São Paulo";"Europe/Moscow"->"Moscou";else->id.substringAfterLast('/').replace('_',' ')}
    fun pages(enabled:Set<DockModule>,hidden:Set<Int> = emptySet()):List<Int> = groups.indices.filter{index-> index==0 || (index !in hidden && groups[index].any{it!=DockModule.CLOCK && it in enabled})}
    fun meetingPriority(events:List<CalendarEvent>,now:Long,fresh:Boolean):Boolean =
        fresh && (Agenda.active(events,now).isNotEmpty() || Agenda.next(events,now)?.let{it.startMillis-now<=300_000L}==true)
    data class Work(val elapsed:Long,val remaining:Long,val percent:Int)
    fun work(now:ZonedDateTime,start:Int,end:Int,working:Boolean):Work? {
        if(!working)return null
        val date=if(start>end && now.hour<end)now.toLocalDate().minusDays(1) else now.toLocalDate()
        val from=date.atTime(if(start==end)0 else start,0).atZone(now.zone)
        val to=(if(start>=end)date.plusDays(1) else date).atTime(if(start==end)0 else end,0).atZone(now.zone)
        val total=Duration.between(from,to).toMillis().coerceAtLeast(1)
        val elapsed=Duration.between(from,now).toMillis().coerceIn(0,total)
        return Work(elapsed,total-elapsed,(elapsed*100/total).toInt())
    }
    fun validZones(raw:String):List<String> = raw.split('\n',',').map{it.trim()}.filter{it.isNotEmpty()}.distinct().take(8).onEach{ZoneId.of(it)}
}
