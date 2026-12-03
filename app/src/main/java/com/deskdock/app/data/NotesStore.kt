package com.deskdock.app.data
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.time.*
import com.deskdock.app.util.ReminderSchedule
data class QuickNote(val id:String,val text:String,val due:Long=0,val notified:Boolean=false,val repeat:String="once",val days:Int=127,val sound:Boolean=true,val visual:Boolean=true,val pendingAt:Long=0,val snoozeUntil:Long=0,val anchor:Int=0,val category:String="general")
class NotesStore(private val context:Context) {
    private val p=context.getSharedPreferences("deskdock_notes",Context.MODE_PRIVATE)
    fun load():List<QuickNote> = synchronized(lock){
        runCatching{val a=JSONArray(p.getString("notes","[]"));(0 until a.length()).map{i->
            val j=a.getJSONObject(i);QuickNote(j.getString("id"),j.getString("text"),j.optLong("due"),j.optBoolean("notified"),j.optString("repeat","once"),j.optInt("days",127),j.optBoolean("sound",true),j.optBoolean("visual",true),j.optLong("pendingAt"),j.optLong("snoozeUntil"),j.optInt("anchor"),com.deskdock.app.util.ReminderCategory.from(j.optString("category")).key)
        }}.getOrDefault(emptyList())
    }
    fun newNote(text:String,due:Long)=QuickNote(UUID.randomUUID().toString(),text,due,false)
    fun save(notes:List<QuickNote>)=synchronized(lock){
        require(notes.size<=50 && notes.all{it.text.isNotBlank() && it.text.length<=500})
        val a=JSONArray();notes.forEach{a.put(JSONObject().put("id",it.id).put("text",it.text).put("due",it.due).put("notified",it.notified).put("repeat",it.repeat).put("days",it.days).put("sound",it.sound).put("visual",it.visual).put("pendingAt",it.pendingAt).put("snoozeUntil",it.snoozeUntil).put("anchor",it.anchor).put("category",it.category))}
        check(p.edit().putString("notes",a.toString()).commit());schedule(notes)
    }
    fun put(id:String,text:String,due:Long,repeat:String,days:Int,sound:Boolean,visual:Boolean,category:String="general")=synchronized(lock){
        ReminderSchedule.validate(text,repeat,days)
        val now=System.currentTimeMillis()
        val items=load().toMutableList();val i=items.indexOfFirst{it.id==id}
        if(id.isNotEmpty() && i<0)throw ReminderSchedule.Invalid("Este lembrete não existe mais. Atualize a lista.")
        if(i<0 && items.size>=50)throw ReminderSchedule.Invalid("Limite de 50 lembretes atingido. Exclua um antes de adicionar.")
        val old=items.getOrNull(i)
        val same=old!=null && old.due==due && old.repeat==repeat && old.days==days
        val start=if(same)due else ReminderSchedule.first(due,now,repeat,days)
        val anchor=if(same)old?.anchor ?: 0 else if(due>0)Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault()).dayOfMonth else 0
        val note=QuickNote(old?.id ?: UUID.randomUUID().toString(),text.trim(),start,if(same)old?.notified==true else false,repeat,days,sound,visual,if(same && visual)old?.pendingAt ?: 0 else 0,if(same && visual)old?.snoozeUntil ?: 0 else 0,anchor,com.deskdock.app.util.ReminderCategory.from(category).key)
        if(i>=0)items[i]=note else items.add(note)
        save(items)
    }
    fun delete(id:String)=synchronized(lock){save(load().filterNot{it.id==id})}
    fun acknowledge(id:String)=synchronized(lock){save(load().map{if(it.id==id)it.copy(pendingAt=0,snoozeUntil=0) else it})}
    fun snooze(id:String,minutes:Int=10)=synchronized(lock){require(minutes in 1..120);save(load().map{if(it.id==id && it.pendingAt>0)it.copy(snoozeUntil=System.currentTimeMillis()+minutes*60_000L)else it})}
    fun pending(now:Long=System.currentTimeMillis())=load().filter{it.visual && it.pendingAt>0 && it.snoozeUntil<=now}.sortedBy{it.pendingAt}
    private fun schedule(notes:List<QuickNote>) {
        DockAutomation.scheduleReminder(context,notes.flatMap{n->listOfNotNull(n.due.takeIf{it>0 && !n.notified},n.snoozeUntil.takeIf{it>0 && n.pendingAt>0})}.minOrNull())
    }
    fun deliverDue()=synchronized(lock){
        val now=System.currentTimeMillis();val notes=load();val fired=mutableListOf<QuickNote>()
        val next=notes.map{n->
            when{
                n.due in 1..now && !n.notified->{
                    fired.add(n)
                    val future=ReminderSchedule.next(n.due,now,n.repeat,n.days,n.anchor)
                    n.copy(due=future ?: n.due,notified=future==null,pendingAt=if(n.visual)n.due else 0,snoozeUntil=0)
                }
                n.pendingAt>0 && n.snoozeUntil in 1..now->{fired.add(n);n.copy(snoozeUntil=0)}
                else->n
            }
        }
        if(fired.isNotEmpty()){
            save(next)
            fired.forEach{n->DockAutomation.notify(context,20000+n.id.hashCode().and(0x3fffffff),"Lembrete DeskDock",n.text,n.sound)}
        }else schedule(notes)
    }
    companion object {private val lock=Any()}
}
