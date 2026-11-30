package com.deskdock.app.data
import android.content.SharedPreferences
import android.os.SystemClock
import org.json.JSONObject
import java.net.*
import android.util.Log
import java.io.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/** Explicit, short-lived local session. Non-sensitive settings only; every write needs phone approval. */
class LocalConfigServer(private val ip:InetAddress,private val prefs:SharedPreferences,private val propose:(JSONObject)->Boolean):Closeable {
    private val server=ServerSocket().also{ socket ->
        try{socket.reuseAddress=true;socket.bind(InetSocketAddress(ip,LocalConfigHttp.PORT),8);socket.soTimeout=1000}
        catch(e:IOException){runCatching{socket.close()};throw e}
    }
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
    private fun html(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")
    private fun page(content:String)="<!doctype html><html lang='pt-BR'><meta charset='utf-8'><meta name='viewport' content='width=device-width, initial-scale=1'><title>DeskDock</title><style>body{font:16px system-ui;max-width:800px;margin:30px auto;padding:0 20px;color:#ecf2f7;background:#121820}fieldset{border:1px solid #40505d;border-radius:10px;margin:16px 0;padding:16px}label{display:block;margin:12px 0}input,button{font:inherit;padding:8px}button{background:#86b8ff;color:#101927;border:0;border-radius:6px;cursor:pointer}input[type=checkbox]{accent-color:#86b8ff}input[type=number]{width:90px}a{color:#86b8ff}small{color:#b5c3cc}</style><h1>DeskDock · Configuração local</h1>"+content+"</html>"
    private fun response(socket:Socket,status:String,body:String){
        val data=page(body).toByteArray(Charsets.UTF_8)
        val output=socket.getOutputStream()
        output.write(("HTTP/1.1 "+status+"\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+data.size+"\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: same-origin\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'\r\n\r\n").toByteArray(Charsets.US_ASCII))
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
    private fun handle(socket:Socket){
        socket.soTimeout=8000
        try{
            val deadline=SystemClock.elapsedRealtime()+15_000L
            val request=LocalConfigHttp.read(BufferedInputStream(socket.getInputStream())){
                if(!isActive() || SystemClock.elapsedRealtime()>deadline)throw LocalConfigHttp.Invalid("Sessão expirada ou envio demorado.")
            }
            if(!LocalConfigHttp.allowedHost(request,host,address)){
                response(socket,"403 Forbidden","Origem de acesso inválida. <a href='/'>Voltar</a>");return
            }
            if(request.method=="GET" && request.path in listOf("/","/login","/save")){
                response(socket,"200 OK","<p>Digite o código exibido no celular. Use apenas sua rede Wi-Fi de confiança.</p><form method='post' action='/login' enctype='application/x-www-form-urlencoded'><label>Código <input name='code' type='password' required autocomplete='off' maxlength='8' inputmode='numeric'></label><button>Abrir configurações</button></form>");return
            }
            if(request.method=="GET" && request.path=="/favicon.ico"){response(socket,"404 Not Found","");return}
            if(request.method!="POST" || request.path !in listOf("/login","/save")){response(socket,"404 Not Found","Página indisponível. <a href='/'>Voltar</a>");return}
            val data=request.form
            if(!MessageDigest.isEqual(token.toByteArray(),data["code"].orEmpty().trim().toByteArray())){
                attempts++;response(socket,"403 Forbidden","Código incorreto. <a href='/'>Tentar novamente</a>");if(attempts>=8)close();return
            }
            if(!isActive()){response(socket,"403 Forbidden","Sessão expirada.");return}
            if(request.path=="/login"){
                val content=try{form()}catch(e:Exception){Log.w("DeskDockConfig","Falha ao montar formulário: "+e.javaClass.simpleName);response(socket,"500 Internal Server Error","Não foi possível carregar as preferências. <a href='/'>Tentar novamente</a>");return}
                response(socket,"200 OK",content);return
            }
            val json=JSONObject()
            SettingsBackup.fields.forEach{f-> when(f.default){
                is Boolean -> json.put(f.key,data[f.key]=="1")
                is Int -> json.put(f.key,data[f.key]?.toIntOrNull() ?: error("Valor inválido"))
            }}
            json.put("module_order",data["module_order"] ?: error("Ordem ausente"))
            val safe=SettingsBackup.validate(json)
            if(propose(safe))response(socket,"200 OK","<p>Solicitação enviada. Confirme as alterações no celular.</p><p><a href='/'>Voltar</a></p>")
            else response(socket,"409 Conflict","Já existe uma solicitação pendente ou o painel foi fechado.")
        }catch(e:LocalConfigHttp.Invalid){runCatching{response(socket,"400 Bad Request",html(e.reason)+" <a href='/'>Tentar novamente</a>")}}
        catch(e:SocketTimeoutException){runCatching{response(socket,"408 Request Timeout","Envio interrompido. <a href='/'>Tentar novamente</a>")}}
        catch(e:Exception){Log.w("DeskDockConfig","Falha na configuração: "+e.javaClass.simpleName);runCatching{response(socket,"400 Bad Request","Não foi possível processar os campos. <a href='/'>Tentar novamente</a>")}}
    }
}
