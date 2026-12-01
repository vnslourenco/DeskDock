package com.deskdock.app.util
import java.time.*
object ReminderSchedule {
    val repeats=listOf("once","daily","weekly","monthly","days")
    class Invalid(message:String):IllegalArgumentException(message)
    fun validate(text:String,repeat:String,days:Int){
        if(text.isBlank())throw Invalid("Informe o texto do lembrete.")
        if(text.trim().length>500)throw Invalid("O texto pode ter no máximo 500 caracteres.")
        if(repeat !in repeats)throw Invalid("Selecione uma opção de repetição válida.")
        if(repeat=="days" && days !in 1..127)throw Invalid("Selecione pelo menos um dia da semana.")
    }
    fun first(due:Long,now:Long,repeat:String,days:Int,zone:ZoneId=ZoneId.systemDefault()):Long{
        if(due==0L){if(repeat=="once")return 0;throw Invalid("Informe o horário do lembrete recorrente.")}
        if(repeat=="once"){
            if(due<=now)throw Invalid("O horário do alerta único precisa estar no futuro. Escolha outra data ou horário.")
            return due
        }
        if(due>now && (repeat!="days" || matchesDay(due,days,zone)))return due
        val anchor=Instant.ofEpochMilli(due).atZone(zone).dayOfMonth
        return next(due,now,repeat,days,anchor,zone) ?: throw Invalid("Não foi possível calcular o próximo horário. Confira os dias selecionados.")
    }
    fun fromWeb(date:String,time:String,repeat:String,now:Long,zone:ZoneId=ZoneId.systemDefault()):Long{
        if(time.isBlank()){
            if(date.isNotBlank())throw Invalid("Informe a hora do alerta.")
            if(repeat!="once")throw Invalid("Informe o horário do lembrete recorrente.")
            return 0L
        }
        val clock=try{LocalTime.parse(time)}catch(_:DateTimeException){throw Invalid("Horário inválido.")}
        val today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day=if(date.isBlank())today else try{LocalDate.parse(date)}catch(_:DateTimeException){throw Invalid("Data inválida.")}
        val stamp=day.atTime(clock).atZone(zone).toInstant().toEpochMilli()
        return if(date.isBlank() && repeat=="once" && stamp<=now)day.plusDays(1).atTime(clock).atZone(zone).toInstant().toEpochMilli() else stamp
    }
    fun next(due:Long,after:Long,repeat:String,days:Int,anchor:Int,zone:ZoneId=ZoneId.systemDefault()):Long? {
        if(due<=0 || repeat=="once")return null
        val original=Instant.ofEpochMilli(due).atZone(zone)
        val current=Instant.ofEpochMilli(maxOf(due,after)).atZone(zone)
        val day=anchor.takeIf{it in 1..31} ?: original.dayOfMonth
        for(i in 0..370){
            val date=current.toLocalDate().plusDays(i.toLong())
            val valid=when(repeat){
                "daily"->true
                "weekly"->date.dayOfWeek==original.dayOfWeek
                "monthly"->date.dayOfMonth==minOf(day,date.lengthOfMonth())
                "days"->(days and (1 shl (date.dayOfWeek.value-1)))!=0
                else->false
            }
            if(valid){val stamp=date.atTime(original.toLocalTime()).atZone(zone).toInstant().toEpochMilli();if(stamp>maxOf(due,after))return stamp}
        }
        return null
    }
    fun matchesDay(due:Long,days:Int,zone:ZoneId=ZoneId.systemDefault())=(days and (1 shl (Instant.ofEpochMilli(due).atZone(zone).dayOfWeek.value-1)))!=0
}
