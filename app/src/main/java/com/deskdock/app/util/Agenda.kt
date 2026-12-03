package com.deskdock.app.util
import com.deskdock.app.model.CalendarEvent

object Agenda {
    fun active(events: List<CalendarEvent>, now: Long) = events.filter { !it.allDay && it.startMillis <= now && it.endMillis > now }.sortedBy { it.endMillis }
    fun next(events: List<CalendarEvent>, now: Long) = events.filter { !it.allDay && it.startMillis > now }.minByOrNull { it.startMillis }
    fun visible(events: List<CalendarEvent>, now: Long) = events.filter { it.endMillis > now }
        .sortedWith(compareBy<CalendarEvent> { if (it.allDay) 1 else 0 }.thenBy { it.startMillis })
    fun minutes(ms: Long) = ((ms.coerceAtLeast(0) + 59_999L) / 60_000L)
    fun duration(ms: Long): String {
        val m = minutes(ms)
        return if (m >= 60) (m / 60).toString() + "h " + (m % 60) + "min" else "$m min"
    }
    fun workTime(hour: Int, start: Int, end: Int): Boolean =
        if (start == end) true else if (start < end) hour in start until end else hour >= start || hour < end
}
