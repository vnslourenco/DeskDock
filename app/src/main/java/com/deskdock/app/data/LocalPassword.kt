package com.deskdock.app.data
import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
class LocalPassword(c:Context){
 private val p=c.getSharedPreferences("deskdock_local_auth",Context.MODE_PRIVATE)
 fun configured()=p.contains("hash") && p.contains("salt")
 private fun derive(password:String,salt:ByteArray):ByteArray{
  val spec=PBEKeySpec(password.toCharArray(),salt,120_000,256)
  return try{SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded}finally{spec.clearPassword()}
 }
 fun set(password:String){require(password.length in 8..128);val salt=ByteArray(16).also{SecureRandom().nextBytes(it)};check(p.edit().putString("salt",Base64.encodeToString(salt,Base64.NO_WRAP)).putString("hash",Base64.encodeToString(derive(password,salt),Base64.NO_WRAP)).commit())}
 fun verify(password:String):Boolean=runCatching{password.length in 8..128 && configured() && MessageDigest.isEqual(derive(password,Base64.decode(p.getString("salt",""),Base64.NO_WRAP)),Base64.decode(p.getString("hash",""),Base64.NO_WRAP))}.getOrDefault(false)
 fun clear(){check(p.edit().clear().commit())}
}
