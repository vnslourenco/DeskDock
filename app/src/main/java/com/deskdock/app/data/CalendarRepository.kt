package com.deskdock.app.data
import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import com.deskdock.app.model.CalendarEvent
import com.deskdock.app.util.DashboardLayout
import java.time.*
class CalendarRepository(private val context:Context){
    data class CalendarState(val events:List<CalendarEvent>,val names:List<String>,val tomorrow:List<CalendarEvent>,val date:String,val week:List<CalendarEvent>,val ignored:List<CalendarEvent>)
    fun loadState(now:Long=System.currentTimeMillis()):CalendarState{
        val zone=ZoneId.systemDefault();val date=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun local(d:LocalDate)=d.atStartOfDay(zone).toInstant().toEpochMilli()
        fun utc(d:LocalDate)=d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val end=date.plusDays(7);val resolver=context.contentResolver;val names=mutableListOf<String>()
        resolver.query(CalendarContract.Calendars.CONTENT_URI,arrayOf(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME),CalendarContract.Calendars.VISIBLE+"=1",null,null)?.use{c->while(c.moveToNext())names.add(c.getString(0) ?: "Calendário")} ?: error("Calendar Provider indisponível")
        val uri=CalendarContract.Instances.CONTENT_URI.buildUpon().also{ContentUris.appendId(it,minOf(local(date),utc(date)));ContentUris.appendId(it,maxOf(local(end),utc(end)))}.build()
        val all=mutableListOf<CalendarEvent>()
        val projection=arrayOf(CalendarContract.Instances.TITLE,CalendarContract.Instances.BEGIN,CalendarContract.Instances.END,CalendarContract.Instances.ALL_DAY,CalendarContract.Instances.EVENT_LOCATION,CalendarContract.Instances.EVENT_ID,CalendarContract.Instances.STATUS,CalendarContract.Instances.SELF_ATTENDEE_STATUS)
        resolver.query(uri,projection,CalendarContract.Instances.VISIBLE+"=1",null,CalendarContract.Instances.BEGIN+" ASC")?.use{c->
            while(c.moveToNext()){
                // Ocorrências canceladas no Outlook ou recusadas pelo usuário não são reuniões.
                if(!c.isNull(6) && c.getInt(6)==CalendarContract.Events.STATUS_CANCELED)continue
                if(!c.isNull(7) && c.getInt(7)==CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED)continue
                val begin=c.getLong(1);val finish=c.getLong(2);val day=c.getInt(3)==1
                val start=if(day)local(Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate())else begin
                val stop=if(day)local(Instant.ofEpochMilli(finish).atZone(ZoneOffset.UTC).toLocalDate())else finish
                if(DashboardLayout.overlaps(start,stop,local(date),local(end)))all.add(CalendarEvent(c.getString(0)?.takeIf{it.isNotBlank()} ?: "Sem título",start,stop,day,c.getString(4),c.getLong(5).toString()+":"+begin))
            }
        } ?: error("Não foi possível consultar os compromissos")
        val skipped=MeetingSkips(context).keys()
        val ignored=all.filter{it.instanceKey in skipped}
        val visible=all.filterNot{it.instanceKey in skipped}
        val today=visible.filter{DashboardLayout.overlaps(it.startMillis,it.endMillis,if(it.allDay)local(date) else now,local(date.plusDays(1)))}
        val tomorrow=visible.filter{DashboardLayout.overlaps(it.startMillis,it.endMillis,local(date.plusDays(1)),local(date.plusDays(2)))}
        return CalendarState(today,names.distinct(),tomorrow,date.toString(),visible,ignored)
    }
}
