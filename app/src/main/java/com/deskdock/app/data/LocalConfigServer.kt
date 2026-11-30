package com.deskdock.app.data
import android.content.SharedPreferences
import android.os.SystemClock
import org.json.JSONObject
import java.net.*
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/** Explicit, short-lived local session. Non-sensitive settings only; every write needs phone approval. */
class LocalConfigServer(private val ip:InetAddress,private val prefs:SharedPreferences,private val propose:(JSONObject)->Boolean):Closeable {
    private val server=ServerSocket().apply{reuseAddress=true;bind(InetSocketAddress(ip,0),4);soTimeout=1000}
    private val token=String.format(Locale.ROOT,"%08d",SecureRandom().nextInt(100_000_000))
    val code=token
    val address="http://"+ip.hostAddress+":"+server.localPort
    private val host=ip.hostAddress+":"+server.localPort
    @Volatile private var active=true
    @Volatile private var currentSocket:Socket?=null
    private val expires=SystemClock.elapsedRealtime()+10*60_000
    private var attempts=0
    private val worker=Thread({
        try{
            while(active && SystemClock.elapsedRealtime()<expires){
                try{server.accept().use{socket->currentSocket=socket;try{if(socket.inetAddress.isSiteLocalAddress && isActive())handle(socket)}finally{currentSocket=null}}}
                catch(_:SocketTimeoutException){}catch(_:IOException){}
            }
        }finally{close()}
    },"DeskDock-local-config").apply{isDaemon=true;start()}
    override fun close(){active=false;runCatching{server.close()};runCatching{currentSocket?.close()}}
    fun isActive()=active && SystemClock.elapsedRealtime()<expires
    private fun readLine(input:InputStream,max:Int=4096):String {
        val buffer=ByteArrayOutputStream()
        val deadline=SystemClock.elapsedRealtime()+4000L
        while(buffer.size()<max){if(!isActive() || SystemClock.elapsedRealtime()>deadline)throw IOException("Expired");val ch=input.read();if(ch<0)throw EOFException();if(ch==10)return buffer.toString("UTF-8").trimEnd('\r');buffer.write(ch)}
        throw IOException("Request line too long")
    }
    private fun html(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")
    private fun page(content:String)="<!doctype html><html lang='pt-BR'><meta charset='utf-8'><meta name='viewport' content='width=device-width, initial-scale=1'><title>DeskDock</title><style>body{font:16px system-ui;max-width:800px;margin:30px auto;padding:0 20px;color:#ecf2f7;background:#121820}fieldset{border:1px solid #40505d;border-radius:10px;margin:16px 0;padding:16px}label{display:block;margin:12px 0}input,button{font:inherit;padding:8px}button{background:#6ed5be;border:0;border-radius:6px}input[type=number]{width:90px}small{color:#b5c3cc}</style><h1>DeskDock · Configuração local</h1>"+content+"</html>"
    private fun response(socket:Socket,status:String,body:String){
        val data=page(body).toByteArray(Charsets.UTF_8)
        val output=socket.getOutputStream()
        output.write(("HTTP/1.1 "+status+"\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+data.size+"\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'\r\n\r\n").toByteArray(Charsets.US_ASCII))
        output.write(data);output.flush()
    }
    private fun form():String=buildString{
        append("<p>Configurações do painel. Alterações precisam ser aprovadas no celular. Não são exibidas credenciais de câmeras.</p><form method='post' action='/save'><input type='hidden' name='code' value='"+token+"'>")
        SettingsBackup.groups.forEach{(group,fields)->
            append("<fieldset><legend>"+html(group)+"</legend>")
            fields.forEach{f->
                val value=SettingsBackup.value(prefs,f)
                append("<label>"+html(f.label)+" ")
                if(value is Boolean)append("<input type='checkbox' name='"+f.key+"' value='1' "+(if(value)"checked" else "")+">")
                else append("<input type='number' required name='"+f.key+"' min='"+f.min+"' max='"+f.max+"' value='"+value+"'>")
                append("</label>")
            }
            append("</fieldset>")
        }
        append("<fieldset><legend>Ordem dos módulos</legend><label>Ordem (separada por vírgulas)<input style='width:95%' name='module_order' value='"+html(SettingsBackup.order(prefs))+"'></label><small>Use os identificadores acima, cada um uma vez.</small></fieldset><button>Enviar para aprovação no celular</button></form>")
    }
    private fun parse(raw:String):Map<String,String> = raw.split("&").filter{it.contains("=")}.associate{
        URLDecoder.decode(it.substringBefore("="),"UTF-8") to URLDecoder.decode(it.substringAfter("="),"UTF-8")
    }
    private fun handle(socket:Socket){
        socket.soTimeout=3000
        try{
            val input=BufferedInputStream(socket.getInputStream())
            val request=readLine(input).split(" ");require(request.size==3)
            val headers=mutableMapOf<String,String>()
            var total=0
            val deadline=SystemClock.elapsedRealtime()+8000L
            while(true){require(SystemClock.elapsedRealtime()<deadline && isActive());val line=readLine(input);if(line.isEmpty())break;total+=line.length;require(total<8192);require(line.contains(":"));val key=line.substringBefore(":").lowercase(Locale.ROOT);require(!headers.containsKey(key));headers[key]=line.substringAfter(":").trim()}
            if(headers["host"]!=host || headers.containsKey("transfer-encoding") || (headers["origin"]!=null && headers["origin"]!=address)){
                response(socket,"403 Forbidden","Acesso local inválido.");return
            }
            if(request[0]=="GET" && request[1]=="/"){
                response(socket,"200 OK","<p>Digite o código exibido no celular. Use apenas sua rede Wi-Fi de confiança.</p><form method='post' action='/login'><label>Código <input name='code' type='password' required autocomplete='off' maxlength='8' inputmode='numeric'></label><button>Abrir configurações</button></form>");return
            }
            if(request[0]!="POST" || request[1] !in listOf("/login","/save")){response(socket,"404 Not Found","Página indisponível.");return}
            require(headers["content-type"]?.startsWith("application/x-www-form-urlencoded")==true)
            val length=headers["content-length"]?.toIntOrNull() ?: 0;require(length in 1..16384)
            val body=ByteArray(length);var offset=0
            while(offset<length){require(SystemClock.elapsedRealtime()<deadline && isActive());val n=input.read(body,offset,length-offset);if(n<0)throw EOFException();offset+=n}
            val data=parse(body.toString(Charsets.UTF_8))
            if(!MessageDigest.isEqual(token.toByteArray(),data["code"].orEmpty().toByteArray())){
                attempts++;response(socket,"403 Forbidden","Código incorreto.");if(attempts>=8)close();return
            }
            if(!isActive()){response(socket,"403 Forbidden","Sessão expirada.");return}
            if(request[1]=="/login"){response(socket,"200 OK",form());return}
            val json=JSONObject()
            SettingsBackup.fields.forEach{f-> when(f.default){
                is Boolean -> json.put(f.key,data[f.key]=="1")
                is Int -> json.put(f.key,data[f.key]?.toIntOrNull() ?: error("Valor inválido"))
            }}
            json.put("module_order",data["module_order"] ?: error("Ordem ausente"))
            val safe=SettingsBackup.validate(json)
            if(propose(safe))response(socket,"200 OK","<p>Solicitação enviada. Confirme as alterações no celular.</p><p><a href='/'>Voltar</a></p>")
            else response(socket,"409 Conflict","Já existe uma solicitação pendente ou o painel foi fechado.")
        }catch(_:Exception){runCatching{response(socket,"400 Bad Request","Solicitação inválida.")}}
    }
}
