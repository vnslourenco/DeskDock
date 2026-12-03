package com.deskdock.app.data
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class FootballCredentials(c:Context){
    private val p=c.getSharedPreferences("deskdock_football",Context.MODE_PRIVATE)
    private val alias="deskdock-football-v1"
    private fun key(create:Boolean):SecretKey{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(alias,null) as? SecretKey)?.let{return it}
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    fun token():String{
        val raw=p.getString("token",null) ?: return ""
        val b=Base64.decode(raw,Base64.NO_WRAP);require(b.size>=28)
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),GCMParameterSpec(128,b.copyOfRange(0,12)))
        return c.doFinal(b.copyOfRange(12,b.size)).toString(Charsets.UTF_8)
    }
    fun competition()=p.getString("competition","BSA") ?: "BSA"
    fun team()=p.getInt("team",0).takeIf{it>0}?.let{FootballTeam(it,p.getString("team_name","Time") ?: "Time")}
    fun save(token:String,competition:String,team:FootballTeam){
        require(token.isNotBlank() && token.length<=256 && competition.matches(Regex("[A-Z0-9]{2,8}")))
        val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true))
        check(p.edit().putString("token",Base64.encodeToString(c.iv+c.doFinal(token.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)).putString("competition",competition).putInt("team",team.id).putString("team_name",team.name).commit())
    }
    fun clear(){p.edit().clear().apply()}
}
