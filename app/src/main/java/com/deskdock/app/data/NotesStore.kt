package com.deskdock.app.data
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class QuickNote(val id:String,val text:String,val due:Long=0,val notified:Boolean=false)
class NotesStore(private val context:Context) {
    private val p=context.getSharedPreferences("deskdock_notes",Context.MODE_PRIVATE)
    fun load():List<QuickNote> = synchronized(lock){
        runCatching{val a=JSONArray(p.getString("notes","[]"));(0 until a.length()).map{i->
            val j=a.getJSONObject(i);QuickNote(j.getString("id"),j.getString("text"),j.optLong("due"),j.optBoolean("notified"))
        }}.getOrDefault(emptyList())
    }
    fun newNote(text:String,due:Long)=QuickNote(UUID.randomUUID().toString(),text,due,false)
    fun save(notes:List<QuickNote>)=synchronized(lock){
        require(notes.size<=50 && notes.all{it.text.isNotBlank() && it.text.length<=500})
        val a=JSONArray();notes.forEach{a.put(JSONObject().put("id",it.id).put("text",it.text).put("due",it.due).put("notified",it.notified))}
        check(p.edit().putString("notes",a.toString()).commit())
        schedule(notes)
    }
    private fun schedule(notes:List<QuickNote>) {
        DockAutomation.scheduleReminder(context,notes.filter{it.due>0 && !it.notified}.minOfOrNull{it.due})
    }
    fun deliverDue()=synchronized(lock){
        val now=System.currentTimeMillis()
        val notes=load()
        val due=notes.filter{it.due in 1..now && !it.notified}
        if(due.isNotEmpty()){
            val ids=due.map{it.id}.toSet()
            save(notes.map{if(it.id in ids)it.copy(notified=true) else it})
            DockAutomation.notify(context,55,"Lembretes DeskDock",due.joinToString("\n"){it.text}.take(500))
        }else schedule(notes)
    }
    companion object {private val lock=Any()}
}
