package com.deskdock.app.data
import android.content.Context
class MeetingSkips(c:Context){
 private val p=c.getSharedPreferences("deskdock_skips",Context.MODE_PRIVATE)
 fun keys():Set<String> = p.getStringSet("instances",emptySet()).orEmpty().toSet()
 fun set(key:String,skip:Boolean){require(key.isNotBlank());val next=keys().toMutableSet();if(skip)next.add(key)else next.remove(key);check(p.edit().putStringSet("instances",next.sortedByDescending{it.substringAfter(':').toLongOrNull() ?: 0}.take(500).toSet()).commit())}
}
