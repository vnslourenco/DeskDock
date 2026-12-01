package com.deskdock.app
import com.deskdock.app.util.ReminderSchedule
import java.time.*
import org.junit.Test
import org.junit.Assert.*
class ReminderScheduleTest{
 private val zone=ZoneId.of("America/Sao_Paulo")
 private fun at(s:String)=LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
 @Test fun weekdays(){val fri=at("2026-12-04T08:00");assertEquals(at("2026-12-07T08:00"),ReminderSchedule.next(fri,fri,"days",31,0,zone))}
 @Test fun monthly(){val jan=at("2027-01-31T09:00");val feb=ReminderSchedule.next(jan,jan,"monthly",127,31,zone)!!;assertEquals(at("2027-02-28T09:00"),feb);assertEquals(at("2027-03-31T09:00"),ReminderSchedule.next(feb,feb,"monthly",127,31,zone))}
 @Test fun skipsMissed(){val first=at("2026-12-01T08:00");assertEquals(at("2026-12-05T08:00"),ReminderSchedule.next(first,at("2026-12-04T09:00"),"daily",127,0,zone));assertNull(ReminderSchedule.next(first,first,"once",127,0,zone))}
}
