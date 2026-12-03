package com.deskdock.app
import com.deskdock.app.model.CalendarEvent
import com.deskdock.app.util.*
import org.junit.Test
import org.junit.Assert.*

class DashboardLayoutTest {
    @Test fun modes() {
        val e = CalendarEvent("meeting",600_000,900_000,false)
        val allDay = CalendarEvent("all day",0,1_000_000,true)
        assertEquals(DashboardMode.NORMAL,DashboardLayout.mode(listOf(e),0,true,true))
        assertEquals(DashboardMode.UPCOMING,DashboardLayout.mode(listOf(e),300_000,true,true))
        assertEquals(DashboardMode.MEETING,DashboardLayout.mode(listOf(e,allDay),600_000,true,true))
        assertEquals(DashboardMode.TOMORROW,DashboardLayout.mode(listOf(e,allDay),900_000,true,true))
        assertEquals(DashboardMode.NORMAL,DashboardLayout.mode(listOf(e),600_000,true,false))
        assertEquals(DashboardMode.NORMAL,DashboardLayout.mode(emptyList(),900_000,false,true))
    }
    @Test fun progressBounds() {
        val e = CalendarEvent("meeting",100,200,false)
        assertEquals(0,DashboardLayout.progress(e,0))
        assertEquals(50,DashboardLayout.progress(e,150))
        assertEquals(100,DashboardLayout.progress(e,201))
        assertEquals(0,DashboardLayout.progress(e.copy(allDay=true),150))
    }
    @Test fun placementAndMalformedOrder() {
        val order = DashboardLayout.order("AGENDA,AGENDA,INVALID,CLOCK")
        assertEquals(listOf(DockModule.AGENDA,DockModule.CLOCK,DockModule.WORK,DockModule.WORLD,DockModule.TIMER,DockModule.FOOTBALL,DockModule.WEATHER,DockModule.FORECAST,DockModule.FX,DockModule.NOTES,DockModule.TASKS,DockModule.WEEK,DockModule.HYDRATION,DockModule.NETWORK,DockModule.RSS),order)
        val placement = DashboardLayout.place(order,setOf(DockModule.CLOCK),setOf(DockModule.AGENDA,DockModule.CLOCK))
        assertEquals(listOf(DockModule.AGENDA),placement.left)
        assertEquals(listOf(DockModule.CLOCK),placement.right)
    }
    @Test fun dayBoundaries() {
        assertFalse(DashboardLayout.overlaps(0,100,100,200))
        assertFalse(DashboardLayout.overlaps(200,300,100,200))
        assertTrue(DashboardLayout.overlaps(50,150,100,200))
        assertTrue(DashboardLayout.overlaps(150,250,100,200))
    }
}
