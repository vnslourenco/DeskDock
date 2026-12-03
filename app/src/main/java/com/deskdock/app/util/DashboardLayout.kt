package com.deskdock.app.util

import com.deskdock.app.model.CalendarEvent

enum class DockModule(val title: String) {
    CLOCK("Relógio"), WEATHER("Clima atual"), FORECAST("Previsão"), AGENDA("Agenda"), FX("Dólar"), TIMER("Temporizador"), WORLD("Relógios internacionais"), NOTES("Anotações"), WORK("Expediente"), NETWORK("Internet e Wi-Fi"), RSS("Notícias"), FOOTBALL("Futebol"), TASKS("Tarefas"), WEEK("Agenda semanal"), HYDRATION("Hidratação")
}
enum class DashboardMode { NORMAL, UPCOMING, MEETING, TOMORROW }
data class Placement(val left: List<DockModule>, val right: List<DockModule>)

object DashboardLayout {
    // 3.11: painel principal em três colunas (relógio/expediente · agenda · clima/dólar).
    val defaultOrder = listOf(DockModule.CLOCK,DockModule.WORK,DockModule.WORLD,DockModule.TIMER,DockModule.FOOTBALL,DockModule.AGENDA,DockModule.WEATHER,DockModule.FORECAST,DockModule.FX,DockModule.NOTES,DockModule.TASKS,DockModule.WEEK,DockModule.HYDRATION,DockModule.NETWORK,DockModule.RSS)
    val defaultRight = setOf(DockModule.WEATHER,DockModule.FORECAST,DockModule.FX,DockModule.NOTES,DockModule.TASKS,DockModule.WEEK,DockModule.HYDRATION,DockModule.NETWORK,DockModule.RSS)
    fun move(order:List<DockModule>,module:DockModule,visibleColumn:List<DockModule>,delta:Int):List<DockModule>{
        val at=visibleColumn.indexOf(module);if(at<0)return order
        val target=visibleColumn.getOrNull(at+delta) ?: return order
        val result=order.toMutableList();val a=result.indexOf(module);val b=result.indexOf(target)
        if(a<0 || b<0)return order
        result[a]=target;result[b]=module;return result
    }
    fun order(raw: String?): List<DockModule> {
        val parsed = raw.orEmpty().split(",").mapNotNull { token -> DockModule.entries.firstOrNull { it.name == token } }.distinct()
        return parsed + defaultOrder.filterNot { it in parsed }
    }
    fun place(order: List<DockModule>, right: Set<DockModule>, enabled: Set<DockModule>): Placement {
        val modules = order.distinct().filter { it in enabled }
        return Placement(modules.filterNot { it in right }, modules.filter { it in right })
    }
    fun mode(events: List<CalendarEvent>, now: Long, tomorrow: Boolean, fresh: Boolean): DashboardMode {
        if (!fresh) return DashboardMode.NORMAL
        if (Agenda.active(events, now).isNotEmpty()) return DashboardMode.MEETING
        val next = Agenda.next(events, now)
        if (next != null && next.startMillis - now <= 5 * 60_000L) return DashboardMode.UPCOMING
        if (next == null && tomorrow) return DashboardMode.TOMORROW
        return DashboardMode.NORMAL
    }
    fun progress(event: CalendarEvent, now: Long): Int {
        if (event.allDay || event.endMillis <= event.startMillis) return 0
        return (((now - event.startMillis).toDouble() / (event.endMillis - event.startMillis)) * 100).toInt().coerceIn(0, 100)
    }
    fun overlaps(begin: Long, end: Long, dayStart: Long, dayEnd: Long) = begin < dayEnd && end > dayStart
}
