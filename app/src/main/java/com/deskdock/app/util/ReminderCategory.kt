package com.deskdock.app.util

/** Stable, non-localized IDs. Unknown/old values fall back to general. */
enum class ReminderCategory(val key:String,val label:String){
    GENERAL("general","Geral"),MEDICINE("medicine","Medicamento"),WATER("water","Hidratação"),TASK("task","Tarefa"),MEETING("meeting","Reunião"),BREAK("break","Pausa");
    companion object { fun from(key:String?)=entries.firstOrNull{it.key==key} ?: GENERAL }
}
