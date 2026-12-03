package com.deskdock.app
import com.deskdock.app.model.CalendarEvent
import com.deskdock.app.util.Agenda
import org.junit.Test
import org.junit.Assert.*
class AgendaTest {
    @Test fun overlappingAndAllDay() {
        val events = listOf(CalendarEvent("all",0,9000,true),CalendarEvent("ended",0,1000,false),
            CalendarEvent("a",0,4000,false),CalendarEvent("b",1000,3000,false),CalendarEvent("next",5000,6000,false))
        assertEquals(listOf("b","a"), Agenda.active(events,2000).map { it.title })
        assertEquals("next",Agenda.next(events,2000)?.title)
        assertEquals(listOf("a","b","next","all"),Agenda.visible(events,2000).map { it.title })
    }
    @Test fun timeRoundingAndOvernight() {
        assertEquals(1L,Agenda.minutes(1))
        assertEquals(0L,Agenda.minutes(-1))
        assertTrue(Agenda.workTime(23,22,6))
        assertTrue(Agenda.workTime(5,22,6))
        assertFalse(Agenda.workTime(6,22,6))
        assertTrue(Agenda.workTime(8,8,18))
    }
}
