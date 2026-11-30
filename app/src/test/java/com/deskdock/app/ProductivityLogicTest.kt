package com.deskdock.app
import com.deskdock.app.util.*
import com.deskdock.app.model.CalendarEvent
import java.time.*
import org.junit.Assert.*
import org.junit.Test
class ProductivityLogicTest {
    @Test fun progressNormalAndOvernight(){
        val now=ZonedDateTime.of(2026,11,30,13,0,0,0,ZoneId.of("America/Sao_Paulo"))
        val work=ProductivityLogic.work(now,8,18,true)!!
        assertEquals(50,work.percent);assertEquals(18_000_000L,work.remaining)
        val night=ProductivityLogic.work(now.withHour(2),22,6,true)!!
        assertEquals(50,night.percent)
        assertNull(ProductivityLogic.work(now,8,18,false))
    }
    @Test fun priorities(){
        val e=CalendarEvent("m",300_000,900_000,false)
        assertTrue(ProductivityLogic.meetingPriority(listOf(e),0,true))
        assertFalse(ProductivityLogic.meetingPriority(listOf(e),0,false))
        assertFalse(ProductivityLogic.meetingPriority(listOf(e),900_000,true))
        assertEquals(listOf(0,3),ProductivityLogic.pages(setOf(DockModule.CLOCK,DockModule.RSS)))
    }
    @Test fun zones(){assertEquals(listOf("Asia/Dubai","Europe/Madrid"),ProductivityLogic.validZones("Asia/Dubai\nEurope/Madrid\nAsia/Dubai"))}
}
