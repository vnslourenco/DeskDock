package com.deskdock.app
import com.deskdock.app.util.*
import com.deskdock.app.model.HourlyForecast
import java.time.*
import org.junit.Test
import org.junit.Assert.*

class ExtraLogicTest {
    @Test fun holidaysAndOvernight() {
        assertEquals(LocalDate.of(2027,3,28),WorkSchedule.easter(2027))
        assertEquals("Consciência Negra",WorkSchedule.holiday(LocalDate.of(2027,11,20),false)?.name)
        assertNull(WorkSchedule.holiday(LocalDate.of(2027,7,9),false))
        assertNotNull(WorkSchedule.holiday(LocalDate.of(2027,7,9),true))
        val friday=ZonedDateTime.of(2027,1,1,9,0,0,0,ZoneId.of("America/Sao_Paulo"))
        assertFalse(WorkSchedule.working(friday,8,18,true,true,false))
        assertEquals(LocalDate.of(2027,1,4),WorkSchedule.nextStart(friday,8,18,true,true,false)?.toLocalDate())
        assertTrue(WorkSchedule.working(friday.plusDays(1).withHour(2),22,6,true,false,false))
    }
    @Test fun forecastAndTimer() {
        val h=HourlyForecast("12:00",22,80,65,true,8.0,100000L)
        assertEquals(h,ExtraLogic.heavyRain(listOf(h),100000L))
        assertNull(ExtraLogic.heavyRain(listOf(h),4000000L))
        assertNull(ExtraLogic.heavyRain(listOf(h.copy(precipitationMm=null,weatherCode=null)),100000L))
        assertEquals(1L,ExtraLogic.secondsLeft(1001,1000))
        assertEquals("01:01:01",ExtraLogic.timerLabel(3661))
    }
}
