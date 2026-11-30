package com.deskdock.app.data
import android.content.SharedPreferences
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class CameraConfig(val name:String,val url:String,val secondary:String="",val ptzEndpoint:String="",val profile:String="") {
    fun stream(sub:Boolean)=if(sub && secondary.isNotBlank())secondary else url
}
class CameraStore(private val prefs:SharedPreferences) {
    private val alias="deskdock-camera-v1"
    @Synchronized private fun key(create:Boolean):SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    private fun encrypt(raw:String):String {
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE,key(true))
        return Base64.encodeToString(c.iv+c.doFinal(raw.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
    }
    private fun decrypt(raw:String):String {
        val bytes=Base64.decode(raw,Base64.NO_WRAP);require(bytes.size>=28)
        val c=Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
        return c.doFinal(bytes.copyOfRange(12,bytes.size)).toString(Charsets.UTF_8)
    }
    private fun parse(raw:String):List<CameraConfig> {
        val a=JSONArray(raw)
        return (0 until a.length()).mapNotNull{i->
            val j=a.getJSONObject(i);val url=j.getString("url")
            if(valid(url))CameraConfig(j.getString("name"),url,j.optString("secondary").takeIf{valid(it)}.orEmpty(),j.optString("ptzEndpoint"),j.optString("profile")) else null
        }
    }
    @Synchronized fun load():List<CameraConfig> {
        prefs.getString("camera_vault",null)?.let{return parse(decrypt(it))}
        val raw=prefs.getString("camera_list",null)
        val legacy=if(raw!=null)parse(raw) else prefs.getString("camera_rtsp_url",null)?.takeIf{valid(it)}?.let{listOf(CameraConfig("Câmera Rua",it))} ?: emptyList()
        if(raw!=null || prefs.contains("camera_rtsp_url"))save(legacy)
        return legacy
    }
    @Synchronized fun save(list:List<CameraConfig>) {
        val a=JSONArray()
        list.forEach{require(valid(it.url) && (it.secondary.isBlank() || valid(it.secondary)));a.put(JSONObject().put("name",it.name).put("url",it.url).put("secondary",it.secondary).put("ptzEndpoint",it.ptzEndpoint).put("profile",it.profile))}
        val encrypted=encrypt(a.toString())
        check(prefs.edit().putString("camera_vault",encrypted).remove("camera_list").remove("camera_rtsp_url").commit())
    }
    companion object {
        fun valid(url:String):Boolean=runCatching {
            val u=Uri.parse(url)
            u.scheme.equals("rtsp",true) && !u.host.isNullOrBlank()
        }.getOrDefault(false)
    }
}
