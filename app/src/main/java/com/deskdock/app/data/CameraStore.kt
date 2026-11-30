package com.deskdock.app.data
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class CameraConfig(val name:String,val url:String)
class CameraStore(private val prefs:SharedPreferences) {
    fun load():List<CameraConfig> {
        val raw=prefs.getString("camera_list",null)
        if(raw==null) return prefs.getString("camera_rtsp_url",null)?.takeIf{valid(it)}?.let{listOf(CameraConfig("Câmera Rua",it))} ?: emptyList()
        return runCatching {
            val a=JSONArray(raw)
            (0 until a.length()).mapNotNull{ i ->
                val j=a.getJSONObject(i);val url=j.getString("url")
                if(valid(url)) CameraConfig(j.getString("name"),url) else null
            }
        }.getOrDefault(emptyList())
    }
    fun save(list:List<CameraConfig>) {
        val a=JSONArray()
        list.forEach{a.put(JSONObject().put("name",it.name).put("url",it.url))}
        prefs.edit().putString("camera_list",a.toString()).putString("camera_rtsp_url",list.firstOrNull()?.url.orEmpty()).apply()
    }
    companion object {
        fun valid(url:String):Boolean=runCatching {
            val u=Uri.parse(url)
            u.scheme.equals("rtsp",true) && !u.host.isNullOrBlank()
        }.getOrDefault(false)
    }
}
