package com.deskdock.app.data
import android.net.Uri
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.io.ByteArrayOutputStream

/** Explicitly configured same-camera LAN endpoint only; relative moves, no indefinite motion. */
object OnvifPtz{
    private fun escape(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;")
    fun valid(endpoint:String,rtsp:String):Boolean=runCatching{
        val u=URL(endpoint);val host=Uri.parse(rtsp).host
        val p=u.host.split(".").map{it.toIntOrNull() ?: -1}
        val local=p.size==4 && p.all{it in 0..255} && (p[0]==10 || (p[0]==192&&p[1]==168) || (p[0]==172&&p[1] in 16..31))
        u.protocol in listOf("http","https") && local && u.host==host && u.userInfo==null && u.ref==null && u.query==null && endpoint.length<=512
    }.getOrDefault(false)
    fun move(config:CameraConfig,x:Double,y:Double,z:Double){
        require(valid(config.ptzEndpoint,config.url) && config.profile.isNotBlank())
        require(listOf(x,y,z).all{it in -0.2..0.2})
        val userInfo=Uri.parse(config.url).userInfo.orEmpty()
        val user=userInfo.substringBefore(':');val password=userInfo.substringAfter(':',"")
        val nonce=ByteArray(16).also{SecureRandom().nextBytes(it)}
        val created=Instant.now().toString()
        val digest=Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest(nonce+created.toByteArray(Charsets.UTF_8)+password.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)
        val auth=if(user.isBlank())"" else "<wsse:Security s:mustUnderstand='1'><wsse:UsernameToken><wsse:Username>"+escape(user)+"</wsse:Username><wsse:Password Type='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest'>"+digest+"</wsse:Password><wsse:Nonce EncodingType='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary'>"+Base64.encodeToString(nonce,Base64.NO_WRAP)+"</wsse:Nonce><wsu:Created>"+created+"</wsu:Created></wsse:UsernameToken></wsse:Security>"
        val xml="<s:Envelope xmlns:s='http://www.w3.org/2003/05/soap-envelope' xmlns:wsse='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd' xmlns:wsu='http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd' xmlns:tptz='http://www.onvif.org/ver20/ptz/wsdl' xmlns:tt='http://www.onvif.org/ver10/schema'><s:Header>"+auth+"</s:Header><s:Body><tptz:RelativeMove><tptz:ProfileToken>"+escape(config.profile)+"</tptz:ProfileToken><tptz:Translation>"+(if(x!=0.0||y!=0.0)"<tt:PanTilt x='$x' y='$y'/>" else "")+(if(z!=0.0)"<tt:Zoom x='$z'/>" else "")+"</tptz:Translation></tptz:RelativeMove></s:Body></s:Envelope>"
        val conn=URL(config.ptzEndpoint).openConnection() as HttpURLConnection
        try{
            conn.connectTimeout=4000;conn.readTimeout=5000;conn.instanceFollowRedirects=false
            conn.requestMethod="POST";conn.doOutput=true;conn.setRequestProperty("Content-Type","application/soap+xml; charset=utf-8; action=\"http://www.onvif.org/ver20/ptz/wsdl/RelativeMove\"")
            val data=xml.toByteArray(Charsets.UTF_8);conn.setFixedLengthStreamingMode(data.size)
            conn.outputStream.use{it.write(data)}
            check(conn.responseCode in 200..299)
            val response=conn.inputStream.use{input->val out=ByteArrayOutputStream();val b=ByteArray(4096);while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<128_000);out.write(b,0,n)};out.toString("UTF-8")}
            check(!Regex("<(?:[\\w.-]+:)?Fault\\b").containsMatchIn(response) && response.contains("RelativeMoveResponse"))
        }finally{conn.disconnect()}
    }
}
