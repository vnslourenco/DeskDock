package com.deskdock.app
import com.deskdock.app.util.*
import org.junit.Assert.*
import org.junit.Test
class LayoutEditorTest{
    @Test fun moveWithinColumn(){
        val order=DashboardLayout.defaultOrder
        val col=listOf(DockModule.CLOCK,DockModule.WEATHER,DockModule.FORECAST)
        val next=DashboardLayout.move(order,DockModule.WEATHER,col,-1)
        assertEquals(listOf(DockModule.WEATHER,DockModule.CLOCK,DockModule.FORECAST),next.filter{it in col})
        assertEquals(order.toSet(),next.toSet())
        assertEquals(order,DashboardLayout.move(order,DockModule.CLOCK,col,-1))
    }
    @Test fun defaults(){
        assertEquals(listOf("America/Sao_Paulo","Europe/Moscow"),ProductivityLogic.validZones(ProductivityLogic.DEFAULT_ZONES))
        assertEquals(17,ProductivityLogic.DEFAULT_END)
        assertTrue(ProductivityLogic.DEFAULT_WEEKENDS_OFF)
    }
}
