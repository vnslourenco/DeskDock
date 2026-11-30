package com.deskdock.app.data

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import com.deskdock.app.model.CalendarEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class CalendarRepository(private val context: Context) {
    data class CalendarState(val events: List<CalendarEvent>, val names: List<String>)

    fun loadState(now: Long = System.currentTimeMillis()): CalendarState {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val utcStart = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val utcEnd = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val names = mutableListOf<String>()
        val cal = CalendarContract.Calendars.CONTENT_URI
        val visible = CalendarContract.Calendars.VISIBLE + "=1"
        val resolver = context.contentResolver
        resolver.query(cal, arrayOf(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME), visible, null, null)
            ?.use { c -> while (c.moveToNext()) names.add(c.getString(0) ?: "Calendário") }
            ?: error("Calendar Provider indisponível")
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, minOf(start, utcStart))
            ContentUris.appendId(it, maxOf(end, utcEnd))
        }.build()
        val projection = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION)
        val events = mutableListOf<CalendarEvent>()
        resolver.query(uri, projection, CalendarContract.Instances.VISIBLE + "=1", null,
            CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
            while (c.moveToNext()) {
                val begin = c.getLong(1)
                val finish = c.getLong(2)
                val allDay = c.getInt(3) == 1
                val relevant = if (allDay) begin < utcEnd && finish > utcStart else begin < end && finish > now
                if (relevant) {
                    // All-day provider timestamps are UTC calendar dates, not local midnight instants.
                    events.add(CalendarEvent(c.getString(0)?.takeIf { it.isNotBlank() } ?: "Sem título",
                        if (allDay) start else begin, if (allDay) end else finish, allDay, c.getString(4)))
                }
            }
        } ?: error("Não foi possível consultar os compromissos")
        return CalendarState(events, names.distinct())
    }
}
