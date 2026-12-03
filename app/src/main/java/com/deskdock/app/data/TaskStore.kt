package com.deskdock.app.data
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID
data class DockTask(val id:String,val title:String,val priority:Int=1,val due:String="",val done:Boolean=false)
class TaskStore(c:Context){
 private val p=c.getSharedPreferences("deskdock_tasks",Context.MODE_PRIVATE)
 fun load():List<DockTask> = synchronized(lock){
  val a=JSONArray(p.getString("tasks","[]"));(0 until a.length()).map{i->val j=a.getJSONObject(i);DockTask(j.getString("id"),j.getString("title"),j.optInt("priority",1),j.optString("due"),j.optBoolean("done"))}
 }
 private fun save(tasks:List<DockTask>){require(tasks.size<=200);val a=JSONArray();tasks.forEach{a.put(JSONObject().put("id",it.id).put("title",it.title).put("priority",it.priority).put("due",it.due).put("done",it.done))};check(p.edit().putString("tasks",a.toString()).commit())}
 fun put(id:String,title:String,priority:Int,due:String)=synchronized(lock){
  val t=title.trim();require(t.isNotEmpty() && t.length<=240 && priority in 0..2 && (due.isEmpty() || runCatching{LocalDate.parse(due);due.length==10}.getOrDefault(false)))
  val items=load().toMutableList();val index=items.indexOfFirst{it.id==id}
  if(id.isEmpty())items.add(DockTask(UUID.randomUUID().toString(),t,priority,due))
  else {require(index>=0);items[index]=items[index].copy(title=t,priority=priority,due=due)}
  save(items)
 }
 fun replaceAll(list:List<DockTask>)=synchronized(lock){save(list)}
 fun toggle(id:String)=synchronized(lock){val items=load();require(items.any{it.id==id});save(items.map{if(it.id==id)it.copy(done=!it.done)else it})}
 fun delete(id:String)=synchronized(lock){save(load().filterNot{it.id==id})}
 companion object{private val lock=Any();fun ordered(tasks:List<DockTask>)=tasks.sortedWith(compareBy<DockTask>{it.done}.thenByDescending{it.priority}.thenBy{it.due.ifBlank{"9999"}})}
}
