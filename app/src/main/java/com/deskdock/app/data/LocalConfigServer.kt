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
import com.deskdock.app.util.DockModule
import com.deskdock.app.util.DashboardLayout
import com.deskdock.app.util.ProductivityLogic

/** Bounded concurrent private-LAN HTTP server. Session + CSRF authentication; settings changes require phone approval. */
class LocalConfigServer(private val ip:InetAddress,private val prefs:SharedPreferences,private val password:LocalPassword,private val tasks:TaskStore,private val tasksChanged:()->Unit,private val notes:NotesStore,private val notesChanged:()->Unit,private val energy:EnergyStore,private val water:HydrationStore,private val waterChanged:()->Unit,private val store:WebSessions,private val propose:(JSONObject,(String)->Unit)->Boolean):Closeable {
    private val server=ServerSocket().also{ socket ->
        try{socket.reuseAddress=true;socket.bind(InetSocketAddress(ip,LocalConfigHttp.PORT),8);socket.soTimeout=1000}
        catch(e:IOException){runCatching{socket.close()};throw e}
    }
    private fun randomToken()=ByteArray(32).also{SecureRandom().nextBytes(it)}.joinToString(""){String.format(Locale.ROOT,"%02x",it.toInt() and 255)}
    private class Session(val csrf:String,val expires:Long){@Volatile var approval="none"}
    private val authLock=Any()
    // Chave = SHA-256 do cookie; persistidas em WebSessions para sobreviver a reinícios do app e do servidor.
    private val sessions=linkedMapOf<String,Session>().apply{store.load().forEach{(h,s)->put(h,Session(s.csrf,s.expires))}}
    private fun persist(){store.save(sessions.mapValues{WebSessions.Stored(it.value.csrf,it.value.expires)})}
    private val nonce=ByteArray(16).also{SecureRandom().nextBytes(it)}.joinToString(""){String.format(Locale.ROOT,"%02x",it.toInt() and 255)}
    val address="http://"+ip.hostAddress+":"+server.localPort
    private val host=ip.hostAddress+":"+server.localPort
    @Volatile private var active=true
    private val sockets=java.util.concurrent.ConcurrentHashMap.newKeySet<Socket>()
    private val workers=java.util.concurrent.ThreadPoolExecutor(4,4,30L,java.util.concurrent.TimeUnit.SECONDS,java.util.concurrent.ArrayBlockingQueue<Runnable>(8),java.util.concurrent.ThreadFactory{r->Thread(r,"DeskDock-http").apply{isDaemon=true}},java.util.concurrent.ThreadPoolExecutor.AbortPolicy())
    private val started=SystemClock.elapsedRealtime()
    private val requests=java.util.concurrent.atomic.AtomicLong()
    private val rejected=java.util.concurrent.atomic.AtomicLong()
    @Volatile private var lastIssue="Nenhuma falha registrada"
    private var attempts=0
    private var lockedUntil=0L
    private val worker=Thread({
        try{
            while(active){
                try{
                    val socket=server.accept()
                    if(!socket.inetAddress.isSiteLocalAddress || !isActive()){socket.close();continue}
                    sockets.add(socket)
                    try{workers.execute{try{socket.use{if(isActive())handle(it)}}finally{sockets.remove(socket)}}}
                    catch(_:java.util.concurrent.RejectedExecutionException){sockets.remove(socket);rejected.incrementAndGet();runCatching{socket.close()}}
                }catch(_:SocketTimeoutException){}catch(_:IOException){if(active)Thread.sleep(100)}
            }
        }finally{close()}
    },"DeskDock-local-config").apply{isDaemon=true;start()}
    override fun close(){active=false;runCatching{server.close()};sockets.forEach{runCatching{it.close()}};sockets.clear();workers.shutdownNow();synchronized(authLock){sessions.clear()}}
    fun isActive()=active
    private fun html(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;")
    private fun page(content:String)="""<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>DeskDock</title>
<style>
*{box-sizing:border-box}[hidden]{display:none!important}body{font:15px system-ui;margin:0;padding:24px;color:#e8eef5;background:#10151d}main{max-width:1440px;margin:auto}h1{font-size:26px;margin:0 0 6px}h2{font-size:18px;margin:0 0 10px}p,small{color:#b2bfce;line-height:1.5}form{margin-top:18px}fieldset{border:1px solid #394553;border-radius:10px;padding:16px;margin:0 0 12px;min-width:0}legend{color:#c6d8ee;font-weight:650}label{display:flex;justify-content:space-between;align-items:center;gap:12px;margin:10px 0}input,button,select{font:inherit;padding:8px;border-radius:6px;border:1px solid #455568;background:#202936;color:#edf3fc}input[type=checkbox],input[type=range]{accent-color:#86b8ff}input[type=number]{width:80px}button{cursor:pointer}button:disabled{opacity:.35;cursor:default}button.primary{background:#86b8ff;color:#101927;border:0;font-weight:700}a{color:#86b8ff}.workspace{display:grid;grid-template-columns:minmax(320px,1.1fr) minmax(350px,1fr);gap:20px;align-items:start}.preview{position:sticky;top:16px;background:#151d28;border:1px solid #394553;border-radius:12px;padding:16px}.tabs,.actions{display:flex;gap:6px;flex-wrap:wrap;margin:10px 0}.tabs button[aria-pressed=true]{border-color:#86b8ff;background:#294368}.screen{background:#050608;border:4px solid #414958;border-radius:12px;padding:12px;min-height:240px}.screenhead{display:flex;align-items:center;flex-wrap:wrap;gap:6px;font-weight:650;font-size:11px;color:var(--accent,#94b4dc);margin-bottom:8px}.screenhead .brand{flex:1;letter-spacing:1px}.headpill{border-radius:5px;background:var(--panel,#10161e);padding:5px;color:#dbe6f1}.miniNav{display:flex;gap:4px;margin:0 0 10px}.miniNav button{flex:1;font-size:10px;padding:5px}.miniNav button[aria-pressed=true]{background:#24344a;border-color:#94b4dc}.tile span{white-space:pre-line}.previewOptions{display:flex;flex-wrap:wrap;align-items:center;gap:8px;margin:10px 0}.previewOptions label{margin:0;justify-content:flex-start}.previewNote{font-size:12px;color:#a8b4c4;padding:8px 0}.restSample{padding:45px 10px;text-align:center;font-size:34px}.restSample small{display:block;font-size:13px}.tile .progress{height:5px;border-radius:3px;background:linear-gradient(to right,var(--accent) 45%,#343f50 45%);margin-top:6px}.offList{display:flex;flex-wrap:wrap;gap:6px;margin:8px 0}.offList button{font-size:11px}.columns{display:grid;grid-template-columns:1fr 1.22fr .9fr;gap:10px}.col{min-width:0}.coltitle{font-size:10px;color:#a8b4c4;letter-spacing:1px;margin:0 0 7px}.tile{display:block;width:100%;text-align:left;padding:10px;margin:0 0 7px;background:var(--panel,#10161e);border:1px solid #354454;overflow-wrap:anywhere}.tile.selected{border:2px solid #86b8ff;padding:9px}.tile.off{opacity:.42}.tile b{display:block;color:var(--accent,#94b4dc);font-size:.8em;margin-bottom:5px}.tile span{display:block;font-size:1.1em;color:#ecf1f8}.tile small{font-size:.7em}.empty{padding:12px;color:#8996a6;font-size:12px;border:1px dashed #46515e}.editor{margin:12px 0 0;padding-top:10px;border-top:1px solid #394553}.editor label{justify-content:flex-start}.savebar{margin-top:10px;padding:12px 0}.savebar button{width:100%}details{margin-bottom:12px}summary{cursor:pointer;color:#c6d8ee;font-weight:650;padding:10px} @media(max-width:860px){.workspace{grid-template-columns:1fr}.preview{position:static;grid-row:1}body{padding:12px}}

body{background:#0c1118;padding:26px 34px;font-size:14px}main{max-width:1500px}h1{font-size:22px;letter-spacing:.03em;padding-bottom:16px;border-bottom:1px solid #293544}h2{font-size:22px}.nav{display:flex;gap:8px;margin:18px 0 24px;flex-wrap:wrap;border-bottom:1px solid #293544;padding-bottom:12px}.nav a{padding:10px 16px;border-radius:7px;text-decoration:none;color:#b8c6d8;font-weight:600}.nav a[aria-current=page]{background:#25374e;color:#a8cbff}.pagehead{display:flex;align-items:center;justify-content:space-between;margin:0 0 20px}.pagehead p{margin:6px 0}.chip{font-size:12px;color:#a8cbff;background:#213149;padding:8px 12px;border-radius:20px}.homegrid{display:grid;grid-template-columns:repeat(auto-fit,minmax(230px,1fr));gap:16px}.service,.itemcard,.error{display:block;border:1px solid #334253;background:#151e2a;padding:20px;border-radius:12px;margin:0 0 12px;text-decoration:none;overflow-wrap:anywhere}.service:hover{border-color:#759bd0}.service small{letter-spacing:.08em;color:#9bbbe4}.service h2{color:#edf3fc;margin:10px 0;font-size:20px}.service p{margin:6px 0}.itemcard summary{padding:4px 0;font-size:16px}.itemcard details{margin:0}.itemcard summary small{font-weight:400}.itemcard .actions form{margin:4px 0}.newitem{background:#151e2a}.newitem label input:not([type=checkbox]),.newitem label select{max-width:70%}.groupnav{display:flex;gap:6px;flex-wrap:wrap;margin-bottom:14px}.groupnav button{font-size:12px}.groupnav button[aria-pressed=true]{background:#294368;border-color:#86b8ff}.settinggroup{padding:20px}.settingrow{min-height:44px;padding:5px 0;border-bottom:1px solid #263342}.settingrow:last-child{border-bottom:0}.settingrow span{flex:1}.searchrow input{max-width:60%}.savebar{display:grid;gap:8px;border-top:1px solid #394553}.savebar a{font-size:12px}.error{border-color:#b17c78}.danger{color:#eeb0aa}input[name=text],input[name=title]{width:min(65%,600px)}input[type=checkbox]{width:18px;height:18px}button:hover{border-color:#8aafd9}button:focus-visible,a:focus-visible,input:focus-visible,select:focus-visible{outline:2px solid #8aafd9;outline-offset:2px}@media(max-width:860px){body{padding:12px}.nav a{padding:8px}.workspace{display:flex;flex-direction:column}.fields,.preview{width:100%}.preview{order:1}.fields{order:0}.settingrow{flex-wrap:wrap}}
</style></head><body><main><h1>DeskDock <small>· Painel de controle</small></h1>"""+content+"</main></body></html>"
    fun diagnostic()="Servidor: "+if(!isActive())"inativo" else "ativo · "+address+" · "+requests.get()+" requisições · "+rejected.get()+" falhas/recusas\nÚltima ocorrência: "+lastIssue
    private fun response(socket:Socket,status:String,body:String,cookie:String?=null,location:String?=null){
        val data=if(status.startsWith("303") || status.startsWith("204"))ByteArray(0) else page(body).toByteArray(Charsets.UTF_8)
        val output=socket.getOutputStream()
        output.write(("HTTP/1.1 "+status+"\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+data.size+"\r\nConnection: close\r\n"+(cookie?.let{"Set-Cookie: "+it+"\r\n"} ?: "")+(location?.let{"Location: "+it+"\r\n"} ?: "")+"Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: same-origin\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'nonce-"+nonce+"'; connect-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'\r\n\r\n").toByteArray(Charsets.US_ASCII))
        output.write(data);output.flush()
    }
    private fun download(socket:Socket,name:String,data:ByteArray){
        val output=socket.getOutputStream()
        output.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: "+data.size+"\r\nConnection: close\r\nContent-Disposition: attachment; filename=\""+name+"\"\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n\r\n").toByteArray(Charsets.US_ASCII))
        output.write(data);output.flush()
    }
    private fun backupPage(session:Session)=nav("backup")+"<div class='pagehead'><div><h2>Backup</h2><p>Inclui configurações, layout, relógios, fontes RSS, tarefas, lembretes, reuniões ignoradas e hidratação. Não inclui câmeras, senha de acesso, histórico de energia nem de falhas.</p></div></div><div class='homegrid'><section class='service'><small>BAIXAR</small><h2>Backup completo</h2><p><a href='/backup.json'>Baixar arquivo .json</a></p><p>Guarde o arquivo no PC. Ele não contém senhas nem endereços de câmeras.</p></section><section class='service'><small>RESTAURAR</small><h2>Enviar backup</h2><form method='post' action='/restore'><input type='hidden' name='code' value='"+session.csrf+"'><input type='hidden' name='data' id='restoreData'><label>Arquivo <input type='file' id='restoreFile' accept='application/json,.json'></label><p id='restoreState'>Escolha o arquivo. A restauração precisa ser aprovada no celular, com o DeskDock aberto.</p><button class='primary' id='restoreButton' disabled>Restaurar</button></form></section></div><script nonce='"+nonce+"'>const f=document.getElementById('restoreFile'),d=document.getElementById('restoreData'),b=document.getElementById('restoreButton'),st=document.getElementById('restoreState');f.addEventListener('change',()=>{const file=f.files[0];b.disabled=true;if(!file)return;if(file.size>300000){st.textContent='Arquivo grande demais para um backup do DeskDock.';return}const r=new FileReader();r.onload=()=>{d.value=r.result;b.disabled=false;st.textContent='Pronto para restaurar: '+file.name};r.readAsText(file)})</script>"
    private fun redirect(socket:Socket,path:String,cookie:String?=null)=response(socket,"303 See Other","",cookie,path)
    private fun fail(socket:Socket,status:String,message:String,back:String="/"){lastIssue=message;rejected.incrementAndGet();response(socket,status,"<section class='error'><h2>Não foi possível concluir</h2><p>"+html(message)+"</p><p><a href='"+back+"'>Voltar</a> · <a href='/status'>Diagnóstico da conexão</a></p><p>Use Voltar do navegador para recuperar o formulário. A última falha real fica registrada no diagnóstico.</p></section>")}
    private fun form(token:String):String=buildString{
        append(nav("settings"))
        append("<div class='pagehead'><div><h2>Configurações do painel</h2><p>Selecione uma categoria. A prévia é ilustrativa. Confirme alterações no celular.</p></div></div><form id='settings' method='post' action='/save'><input type='hidden' name='code' value='"+token+"'><input type='hidden' name='baseline' value='"+SettingsBackup.fingerprint(prefs)+"'><input type='hidden' name='module_order' value='"+html(SettingsBackup.order(prefs))+"'>")
        append("<div class='workspace'><div class='fields'><div class='groupnav' id='groupnav'></div><label class='searchrow'>Buscar configuração <input id='settingSearch' placeholder='Ex.: brilho, agenda, rotação'></label>")
        SettingsBackup.groups.filterKeys{it!="Posição e tamanho"}.forEach{(group,fields)->
            append("<fieldset class='settinggroup' data-group='"+html(group)+"'><legend>"+html(group)+"</legend>")
            fields.forEach{f->
                val value=SettingsBackup.value(prefs,f)
                append("<label class='settingrow'><span>"+html(f.label)+"</span> ")
                if(value is Boolean)append("<input type='checkbox' name='"+f.key+"' value='1' "+(if(value)"checked" else "")+">")
                else if(f.key=="accent" || f.key=="surface_theme"){
                    val options=if(f.key=="accent")listOf("Azul aço","Azul vivo","Âmbar","Lavanda","Coral","Monocromático") else listOf("Grafite azulado","Neutro","Meia-noite")
                    append("<select name='"+f.key+"'>")
                    options.forEachIndexed{i,v->append("<option value='"+i+"'"+(if(value==i)" selected" else "")+">"+html(v)+"</option>")}
                    append("</select>")
                }else append("<input type='number' required name='"+f.key+"' min='"+f.min+"' max='"+f.max+"' value='"+value+"'>")
                append("</label>")
            }
            append("</fieldset>")
        }
        SettingsBackup.groups.getValue("Posição e tamanho").forEach{f->
            val v=SettingsBackup.value(prefs,f);val value=if(v is Boolean){if(v)"1" else "0"}else v.toString()
            append("<input type='hidden' name='"+f.key+"' value='"+value+"'>")
        }
        append("</div><aside class='preview'><h2>Prévia dos painéis</h2><small>Dados de exemplo. Selecione um módulo para editar. A prévia mostra os controles e os módulos ativos, mas não é uma captura pixel a pixel do celular.</small><div class='tabs' id='tabs'></div><div class='previewOptions'><label>Simular <select id='scenario'><option value='day'>Expediente</option><option value='meeting'>Reunião</option><option value='tomorrow'>Agenda encerrada</option><option value='night'>Fora do expediente</option><option value='rain'>Chuva forte</option><option value='hot'>Bateria quente</option></select></label></div><div class='screen' id='screen'><div class='screenhead' id='screenHeader'></div><div class='miniNav' id='miniNav'></div><div class='restSample' id='restSample' hidden>19:30<small>Modo descanso · toque para configurações</small></div><div class='columns' id='columns'><div class='col'><p class='coltitle'>ESQUERDA</p><div id='left'></div></div><div class='col'><p class='coltitle'>CENTRO · AGENDA</p><div id='middle'></div></div><div class='col'><p class='coltitle'>DIREITA</p><div id='right'></div></div></div><div id='cameraMini' class='previewNote' hidden>Miniatura ao vivo · toque para ampliar</div></div><div id='previewNote' class='previewNote'></div><div class='offList' id='offList'></div><div class='editor' id='editor'></div><small>Relógio e expediente compartilham posição e tamanho entre os painéis. Configurações de tempo, alertas e proteção da tela são comportamentais; a prévia não executa essas funções.</small><div class='savebar'><div id='saveState' role='status' aria-live='polite'>Nenhuma alteração enviada.</div><button class='primary' type='submit' id='saveButton'>Salvar configurações</button><a href='/approval'>Consultar última solicitação</a></div><button type='button' id='resetLayout'>Restaurar layout padrão</button><noscript><p>Ative JavaScript para editar a prévia.</p></noscript></aside></div></form>")
        val modules=JSONObject().apply{DockModule.entries.forEach{put(it.name,it.title)}}
        val groups=org.json.JSONArray().apply{ProductivityLogic.groups.forEach{g->put(org.json.JSONArray(g.map{it.name}))}}
        val names=org.json.JSONArray(ProductivityLogic.names)
        val defaults=org.json.JSONArray(DashboardLayout.defaultOrder.map{it.name})
        val defaultRight=org.json.JSONArray(DashboardLayout.defaultRight.map{it.name})
        append("<script nonce='"+nonce+"'>const labels="+modules+";const groups="+groups+";const names="+names+";const defaultOrder="+defaults+";const defaultRight="+defaultRight+";")
        append(PREVIEW_SCRIPT)
        append("</script>")
    }
    private fun login()="<section class='service' style='max-width:460px;margin:32px auto'><h2>Entrar no DeskDock</h2><p>Acesso local. Use exclusivamente sua rede Wi-Fi de confiança; HTTP não é criptografado.</p><form method='post' action='/login'><label>Senha <input name='password' type='password' required minlength='8' maxlength='128' autocomplete='current-password'></label><button class='primary'>Entrar</button></form></section>"
    private fun nav(current:String)=buildString{
        append("<nav class='nav'>")
        listOf("" to "Início","settings" to "Configurações","tasks" to "Tarefas","reminders" to "Lembretes","hydration" to "Hidratação","energy" to "Energia","backup" to "Backup","status" to "Conexão").forEach{(path,label)->append("<a href='/"+path+"'"+(if(path==current)" aria-current='page'" else "")+">"+label+"</a>")}
        append("</nav>")
    }
    private fun home(session:Session)=nav("")+"<div class='pagehead'><div><h2>Central DeskDock</h2><p>Painel de gerenciamento na sua rede local</p></div><span class='chip'>● Conectado</span></div><div class='homegrid'><a class='service' href='/settings'><small>PAINÉIS</small><h2>Configurações</h2><p>Organize módulos, layout, aparência e rotação.</p></a><a class='service' href='/tasks'><small>PRODUTIVIDADE</small><h2>"+tasks.load().count{!it.done}+" tarefas pendentes</h2><p>Cadastre e gerencie tarefas.</p></a><a class='service' href='/reminders'><small>ALERTAS</small><h2>"+notes.load().count{it.due>0 && !it.notified}+" lembretes ativos</h2><p>Horário, repetição, som e destaque visual.</p></a><a class='service' href='/status'><small>CONEXÃO LOCAL</small><h2>Servidor web</h2><p>Diagnóstico e estado das solicitações.</p></a></div><form method='post' action='/logout'><input type='hidden' name='code' value='"+session.csrf+"'><button>Sair da sessão</button></form>"
    private fun approval(session:Session):String {
        val state=session.approval
        val label=when(state){"pending"->"Aguardando aprovação no celular";"applied"->"Configurações aplicadas";"rejected"->"Alterações recusadas ou canceladas";"failed"->"Falha ao aplicar no celular";"unchanged"->"Nenhuma alteração";else->"Nenhuma solicitação enviada"}
        return nav("settings")+"<section class='service'><h2>"+label+"</h2><p><a href='/approval'>Atualizar status</a> · <a href='/settings'>Voltar às configurações</a></p></section>"+if(state=="pending")"<script nonce='"+nonce+"'>setTimeout(()=>location.replace('/approval'),2000)</script>" else ""
    }
    private fun statusPage(session:Session)=nav("status")+"<h2>Diagnóstico da conexão</h2><div class='homegrid'><section class='service'><small>ENDEREÇO</small><h2>"+html(address)+"</h2><p>Tempo ativo: "+((SystemClock.elapsedRealtime()-started)/1000)+" s</p></section><section class='service'><small>REQUISIÇÕES</small><h2>"+requests.get()+"</h2><p>Falhas e recusas: "+rejected.get()+"</p></section><section class='service'><small>ÚLTIMA OCORRÊNCIA</small><p>"+html(lastIssue)+"</p></section><section class='service'><small>SESSÃO</small><p>Expira em "+((session.expires-System.currentTimeMillis()).coerceAtLeast(0)/60000)+" min</p><p><a href='/approval'>Status da configuração</a></p></section></div><p><a href='/status'>Atualizar diagnóstico</a></p>"

    private fun taskPage(session:Session):String=buildString{
        append(nav("tasks")+"<div class='pagehead'><div><h2>Minhas tarefas</h2><p>Organize suas pendências e prazos.</p></div></div>")
        fun hidden(id:String)="<input type='hidden' name='code' value='"+session.csrf+"'><input type='hidden' name='id' value='"+html(id)+"'>"
        fun fields(t:DockTask?){
            append("<label>Tarefa <input name='title' required maxlength='240' value='"+html(t?.title.orEmpty())+"'></label><label>Prioridade <select name='priority'>")
            listOf("Baixa","Normal","Alta").forEachIndexed{i,v->append("<option value='"+i+"'"+(if((t?.priority ?: 1)==i)" selected" else "")+">"+v+"</option>")}
            append("</select></label><label>Prazo <input type='date' name='due' value='"+html(t?.due.orEmpty())+"'></label>")
        }
        append("<fieldset class='newitem'><legend>Nova tarefa</legend><form method='post' action='/task-put'>"+hidden(""));fields(null);append("<button class='primary'>Adicionar</button></form></fieldset>")
        val items=TaskStore.ordered(tasks.load())
        append("<p>"+items.count{!it.done}+" pendentes · "+items.count{it.done}+" concluídas</p>")
        items.forEach{t->
            append("<section class='itemcard'><details><summary>"+html(if(t.done)"Concluída · "+t.title else t.title)+"<small> · "+html(t.due.ifBlank{"Sem prazo"})+" · "+listOf("Baixa","Normal","Alta").getOrElse(t.priority){"Normal"}+"</small></summary><form method='post' action='/task-put'>"+hidden(t.id));fields(t);append("<button>Salvar edição</button></form></details><div class='actions'>")
            append("<form method='post' action='/task-toggle'>"+hidden(t.id)+"<button>"+(if(t.done)"Reabrir" else "Concluir")+"</button></form><form method='post' action='/task-delete'>"+hidden(t.id)+"<button class='danger'>Excluir</button></form></div></section>")
        }
    }
    private fun remindersPage(session:Session):String=buildString{
        append(nav("reminders")+"<div class='pagehead'><div><h2>Lembretes e alertas</h2><p>Horários no fuso do celular. Para alertas recorrentes, basta indicar a hora; a próxima ocorrência válida será calculada automaticamente. Data opcional. Para anotações sem alerta, deixe data e hora vazias.</p></div></div>")
        fun hidden(n:QuickNote?)="<input type='hidden' name='code' value='"+session.csrf+"'><input type='hidden' name='id' value='"+html(n?.id.orEmpty())+"'>"
        fun fields(n:QuickNote?){
            val stamp=n?.due?.takeIf{it>0}?.let{java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"))}.orEmpty()
            append("<label>Categoria <select name='category'>")
            com.deskdock.app.util.ReminderCategory.entries.forEach{c->append("<option value='"+c.key+"'"+(if(com.deskdock.app.util.ReminderCategory.from(n?.category)==c)" selected" else "")+">"+html(c.label)+"</option>")}
            append("</select></label>")
            append("<label>Informação <input name='text' required maxlength='500' value='"+html(n?.text.orEmpty())+"'></label><label>Data inicial (opcional) <input type='date' name='date' value='"+stamp.substringBefore('T').takeIf{stamp.isNotEmpty()}.orEmpty()+"'></label><label>Horário <input type='time' name='time' value='"+stamp.substringAfter('T',"")+"'></label><label>Repetição <select name='repeat'>")
            listOf("once" to "Uma vez / anotação","daily" to "Diariamente","weekly" to "Semanalmente","monthly" to "Mensalmente","days" to "Dias selecionados").forEach{(k,v)->append("<option value='"+k+"'"+(if((n?.repeat ?: "once")==k)" selected" else "")+">"+v+"</option>")}
            append("</select></label><p>Dias da semana (repetição por dias)</p><div class='actions'>")
            listOf("Seg","Ter","Qua","Qui","Sex","Sáb","Dom").forEachIndexed{i,v->append("<label><input type='checkbox' name='day"+i+"' value='1'"+(if(((n?.days ?: 127) and (1 shl i))!=0)" checked" else "")+">"+v+"</label>")}
            append("</div><label>Destaque visual <input name='visual' type='checkbox' value='1'"+(if(n?.visual!=false)" checked" else "")+"></label><label>Som <input name='sound' type='checkbox' value='1'"+(if(n?.sound!=false)" checked" else "")+"></label>")
        }
        append("<fieldset class='newitem'><legend>Novo alerta</legend><form method='post' action='/note-put'>"+hidden(null));fields(null);append("<button class='primary'>Adicionar</button></form></fieldset>")
        notes.load().forEach{n->
            append("<section class='itemcard'><details><summary>"+html(n.text)+" · "+html(com.deskdock.app.util.ReminderCategory.from(n.category).label)+(if(n.pendingAt>0)" · Pendente" else if(n.notified)" · Encerrado" else "")+"<small> · "+(if(n.due>0)java.time.Instant.ofEpochMilli(n.due).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm")) else "Sem horário")+"</small></summary><form method='post' action='/note-put'>"+hidden(n));fields(n);append("<button>Salvar edição</button></form></details><div class='actions'>")
            if(n.pendingAt>0)append("<form method='post' action='/note-ack'>"+hidden(n)+"<button>Concluir alerta</button></form><form method='post' action='/note-snooze'>"+hidden(n)+"<button>Adiar 10 min</button></form>")
            append("<form method='post' action='/note-delete'>"+hidden(n)+"<button class='danger'>Excluir</button></form></div></section>")
        }
    }
    private fun waterPage(session:Session):String=buildString{
        val w=water.status(DockSettings.read(prefs).waterGoal)
        append(nav("hydration")+"<h2>Hidratação</h2><section class='service'><h2>"+w.today+" / "+w.goal+" ml</h2><progress value='"+w.today.coerceAtMost(w.goal)+"' max='"+w.goal+"'></progress><div class='actions'>")
        listOf(200,300,500).forEach{append("<form method='post' action='/water-add'><input type='hidden' name='code' value='"+session.csrf+"'><input type='hidden' name='ml' value='"+it+"'><button>+"+it+" ml</button></form>")}
        append("</div><form method='post' action='/water-add'><input type='hidden' name='code' value='"+session.csrf+"'><label>Outro volume (ml)<input type='number' name='ml' min='1' max='2000' required></label><button>Registrar</button></form></section><h2>Últimos sete dias</h2>")
        w.days.forEach{(date,ml)->append("<p>"+html(date)+" · "+ml+" ml</p>")}
    }
    private fun energyPage():String=buildString{
        val s=energy.status;val m=s.sample
        val fmt=java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm")
        fun at(t:Long)=java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).format(fmt)
        append(nav("energy")+"<h2>Energia e bateria</h2><p>Dados observados enquanto o DeskDock está em execução. A proteção não desliga o carregador.</p><div class='homegrid'>")
        listOf("BATERIA" to (m?.percent?.let{"$it%"} ?: "—"),"TEMPERATURA" to (m?.temperature?.let{"$it °C"} ?: "—"),"ALIMENTAÇÃO" to (when(m?.plugged){true->"Conectada";false->"Desconectada";null->"—"}),"PROTEÇÃO" to ("Nível "+s.stage),"CORRENTE" to (m?.currentMa?.let{"$it mA"} ?: "Indisponível"),"TENSÃO" to (m?.voltageMv?.let{"$it mV"} ?: "Indisponível"),"AUTONOMIA" to (s.minutes?.let{"~"+it/60+"h "+it%60+"min"} ?: "Sem estimativa")).forEach{(k,v)->append("<section class='service'><small>"+k+"</small><h2>"+html(v)+"</h2></section>")}
        append("</div><h2>Interrupções observadas</h2>")
        val events=energy.events()
        if(events.isEmpty())append("<p>Nenhuma mudança observada.</p>")
        events.take(50).forEach{append("<p>"+at(it.at)+" · "+(if(it.plugged)"Restabelecida" else "Desconectada")+"</p>")}
        val history=energy.history()
        append("<h2>Histórico de sete dias</h2><p>Amostras a cada cinco minutos, quando ativo. Intervalos sem dados não comprovam disponibilidade.</p><div style='overflow:auto;max-height:480px'><table style='width:100%;text-align:left'><thead><tr><th>Horário</th><th>Carga</th><th>Temperatura</th><th>Energia</th><th>Corrente</th><th>Tensão</th></tr></thead><tbody>")
        history.forEach{h->append("<tr><td>"+at(h.at)+"</td><td>"+(h.percent?.let{"$it%"} ?: "—")+"</td><td>"+(h.temperature?.let{"$it °C"} ?: "—")+"</td><td>"+(when(h.plugged){true->"Sim";false->"Não";null->"—"})+"</td><td>"+(h.currentMa ?: "—")+"</td><td>"+(h.voltageMv ?: "—")+"</td></tr>")}
        append("</tbody></table></div><p><a href='/energy'>Atualizar</a></p>")
    }
    private fun handle(socket:Socket){
        socket.soTimeout=4000
        var back="/"
        var requestStarted=false
        try{
            val deadline=SystemClock.elapsedRealtime()+15_000L
            val input=BufferedInputStream(socket.getInputStream());input.mark(1)
            if(input.read()<0)return
            requestStarted=true;input.reset()
            val req=LocalConfigHttp.read(input){if(!isActive() || SystemClock.elapsedRealtime()>deadline)throw LocalConfigHttp.Invalid("Tempo limite da solicitação excedido.")}
            requests.incrementAndGet()
            if(!LocalConfigHttp.allowedHost(req,host,address)){fail(socket,"403 Forbidden","Endereço ou origem inválida. Abra o endereço IP indicado no celular.");return}
            val now=SystemClock.elapsedRealtime();val wall=System.currentTimeMillis()
            val sid=req.headers["cookie"].orEmpty().split(';').map{it.trim()}.firstOrNull{it.startsWith("deskdock=")}?.substringAfter('=')
            val session=synchronized(authLock){if(sessions.entries.removeAll{it.value.expires<=wall})persist();sid?.let{sessions[WebSessions.hash(it)]}}
            if(req.method=="POST" && req.path=="/login"){
                val result=synchronized(authLock){
                    if(now<lockedUntil)"locked" to "" else if(!password.verify(req.form["password"].orEmpty())){
                        attempts++;if(attempts>=5){lockedUntil=now+300_000;attempts=0};"invalid" to ""
                    }else{
                        attempts=0;val id=randomToken();val next=Session(randomToken(),wall+12*3_600_000L)
                        if(sessions.size>=8)sessions.remove(sessions.keys.first());sessions[WebSessions.hash(id)]=next;persist();"ok" to id
                    }
                }
                when(result.first){
                    "locked"->fail(socket,"429 Too Many Requests","Muitas tentativas. Tente novamente em cinco minutos.")
                    "invalid"->response(socket,"403 Forbidden","<p>Senha incorreta.</p>"+login())
                    else->redirect(socket,"/","deskdock="+result.second+"; Path=/; HttpOnly; SameSite=Strict; Max-Age=43200")
                }
                return
            }
            if(req.method=="HEAD"){response(socket,"204 No Content","");return}
            if(req.method=="GET"){
                if(req.path=="/favicon.ico"){response(socket,"204 No Content","");return}
                if(session==null){response(socket,"200 OK",login());return}
                when(req.path){"/"->response(socket,"200 OK",home(session));"/tasks"->response(socket,"200 OK",taskPage(session));"/reminders"->response(socket,"200 OK",remindersPage(session));"/settings"->response(socket,"200 OK",form(session.csrf));"/hydration"->response(socket,"200 OK",waterPage(session));"/energy"->response(socket,"200 OK",energyPage());"/approval"->response(socket,"200 OK",approval(session));"/status"->response(socket,"200 OK",statusPage(session));"/backup"->response(socket,"200 OK",backupPage(session));"/backup.json"->{val b=LocalServerBus.backup?.invoke();if(b==null)fail(socket,"503 Service Unavailable","Backup indisponível no momento.","/backup") else download(socket,"DeskDock-backup-"+java.time.LocalDate.now()+".json",b.toByteArray(Charsets.UTF_8))};else->fail(socket,"404 Not Found","Página não encontrada.")}
                return
            }
            if(req.method!="POST" || session==null || !MessageDigest.isEqual(session.csrf.toByteArray(),req.form["code"].orEmpty().toByteArray())){fail(socket,"403 Forbidden","Sessão expirada ou formulário antigo. Entre novamente e reabra a página.");return}
            val data=req.form
            back=when{req.path.startsWith("/task-")->"/tasks";req.path.startsWith("/note-")->"/reminders";req.path=="/water-add"->"/hydration";req.path=="/restore"->"/backup";req.path=="/save"->"/settings";else->"/"}
            when(req.path){
                "/logout"->{synchronized(authLock){sid?.let{sessions.remove(WebSessions.hash(it))};persist()};redirect(socket,"/","deskdock=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0")}
                "/task-put","/task-toggle","/task-delete"->{
                    val id=data["id"].orEmpty()
                    when(req.path){
                        "/task-put"->{require(data["title"].orEmpty().trim().isNotBlank()){ "Informe o título da tarefa." };val priority=data["priority"]?.toIntOrNull();require(priority!=null && priority in 0..2){"Prioridade inválida."};tasks.put(id,data["title"].orEmpty(),priority,data["due"].orEmpty())}
                        "/task-toggle"->tasks.toggle(id)
                        else->tasks.delete(id)
                    }
                    tasksChanged();redirect(socket,"/tasks")
                }
                "/note-put","/note-delete","/note-ack","/note-snooze"->{
                    val id=data["id"].orEmpty()
                    when(req.path){
                        "/note-put"->{
                            val old=notes.load().firstOrNull{it.id==id}
                            val repeat=data["repeat"].orEmpty()
                            val parsed=com.deskdock.app.util.ReminderSchedule.fromWeb(data["date"].orEmpty(),data["time"].orEmpty(),repeat,System.currentTimeMillis())
                            val due=if(old!=null && old.due/60000==parsed/60000)old.due else parsed
                            val days=if(repeat=="days")(0..6).sumOf{if(data["day"+it]=="1")1 shl it else 0} else 127
                            notes.put(id,data["text"].orEmpty(),due,repeat,days,data["sound"]=="1",data["visual"]=="1",data["category"] ?: old?.category ?: "general")
                        }
                        "/note-delete"->notes.delete(id)
                        "/note-ack"->notes.acknowledge(id)
                        else->notes.snooze(id)
                    }
                    notesChanged();redirect(socket,"/reminders")
                }
                "/restore"->{
                    val bundle=try{BackupBundle.decode(data["data"].orEmpty())}catch(e:Exception){fail(socket,"422 Unprocessable Content","Backup inválido: "+(e.message?.take(140) ?: "arquivo não reconhecido"),"/backup");return}
                    synchronized(session){
                        if(session.approval=="pending"){fail(socket,"409 Conflict","Já existe uma solicitação aguardando aprovação no celular.","/approval");return}
                        session.approval="pending"
                        val restorer=LocalServerBus.restorer
                        if(restorer==null || !restorer(bundle){outcome->session.approval=outcome}){session.approval="rejected";fail(socket,"409 Conflict","Abra o DeskDock na tela do celular para aprovar a restauração.","/backup");return}
                    }
                    redirect(socket,"/approval")
                }
                "/water-add"->{water.add(data["ml"]?.toIntOrNull() ?: 0,DockSettings.read(prefs).waterGoal);waterChanged();redirect(socket,"/hydration")}
                "/save"->{
                    if(data["baseline"]!=SettingsBackup.fingerprint(prefs)){fail(socket,"409 Conflict","As configurações foram alteradas desde que esta página foi aberta. Recarregue para evitar sobrescrever alterações.","/settings");return}
                    val json=SettingsBackup.fromForm(data)
                    val before=SettingsBackup.snapshot(prefs)
                    val delta=JSONObject()
                    val keys=json.keys();while(keys.hasNext()){val key=keys.next();if(json.get(key)!=before.opt(key))delta.put(key,json.get(key))}
                    if(delta.length()==0){session.approval="unchanged";redirect(socket,"/approval");return}
                    synchronized(session){
                        if(session.approval=="pending"){fail(socket,"409 Conflict","Já existe uma solicitação aguardando aprovação. Confirme ou rejeite no celular.","/approval");return}
                        session.approval="pending"
                        if(!propose(delta){outcome->session.approval=outcome}){
                            session.approval="rejected";fail(socket,"409 Conflict","Abra o DeskDock na tela do celular para aprovar alterações de configuração, ou conclua a solicitação pendente. Tarefas, lembretes e hidratação não precisam de aprovação.","/approval");return
                        }
                    }
                    redirect(socket,"/approval")
                }
                else->fail(socket,"404 Not Found","Ação não encontrada.")
            }
        }catch(e:LocalConfigHttp.Invalid){runCatching{fail(socket,"400 Bad Request",e.reason,back)}}
        catch(e:SocketTimeoutException){if(requestStarted)runCatching{fail(socket,"408 Request Timeout","Envio interrompido: tempo limite excedido.",back)}}
        catch(e:java.time.format.DateTimeParseException){runCatching{fail(socket,"422 Unprocessable Content","Data ou horário inválido. Confira os campos.",back)}}
        catch(e:com.deskdock.app.util.ReminderSchedule.Invalid){runCatching{fail(socket,"422 Unprocessable Content",e.message ?: "Lembrete inválido.",back)}}
        catch(e:IllegalArgumentException){runCatching{fail(socket,"422 Unprocessable Content",e.message?.takeIf{it.startsWith("Informe")||it.startsWith("Prioridade")||it.startsWith("Campo")||it.startsWith("Ordem")} ?: if(back=="/reminders")"Confira o texto, horário futuro, repetição, dias da semana e limite de 50 lembretes." else if(back=="/tasks")"Confira título, prazo, prioridade e limite de 200 tarefas." else "Verifique os campos e os limites das configurações.",back)}}
        catch(e:IOException){if(requestStarted)Log.d("DeskDockConfig","Cliente encerrou conexão durante a solicitação") }
        catch(e:Exception){Log.w("DeskDockConfig","Solicitação: "+e.javaClass.simpleName);runCatching{fail(socket,"500 Internal Server Error","Falha interna ao processar ("+e.javaClass.simpleName+"). Consulte o diagnóstico.",back)}}
    }
    companion object { private val PREVIEW_SCRIPT = """
const f=document.getElementById('settings'), by=id=>document.getElementById(id), field=k=>f.elements.namedItem(k);
let page=0, selected=null;
const samples={CLOCK:'14:30',WEATHER:'26 °C · Parcialmente nublado',FORECAST:'15h 26° · 16h 25° · 17h 24°',AGENDA:'Próxima reunião · 15:00',FX:'R$ 5,5000',TIMER:'00:05:00',WORLD:'São Paulo 14:30\nMoscou 20:30',NOTES:'Lembrete de exemplo',WORK:'Expediente até 17:00',NETWORK:'Internet · 24 ms · Wi-Fi',RSS:'Notícia de exemplo · G1 / ge',FOOTBALL:'Corinthians · último resultado / próximo jogo',TASKS:'2 tarefas pendentes',WEEK:'Próximos 7 dias · compromissos',HYDRATION:'800 / 2000 ml · +200 / +300 / +500'};
const keys={WEATHER:'module_weather',FORECAST:'module_weather',AGENDA:'module_agenda',FX:'module_fx',TIMER:'module_timer',WORLD:'module_world',NOTES:'module_notes',WORK:'module_work',RSS:'module_rss',FOOTBALL:'module_football',TASKS:'module_tasks',WEEK:'module_week',HYDRATION:'module_hydration'};
const colors=['#94b4dc','#76b0f7','#e5b371','#c1a9f7','#ee989d','#e0e5eb'], panels=['#10161e','#151517','#0c0f14'];
const order=()=>field('module_order').value.split(',');const isRight=m=>field('right_'+m).value==='1';const size=m=>Number(field('size_'+m).value);
const on=k=>!!field(k)?.checked, val=k=>field(k)?.value||'';
const enabled=m=>m==='CLOCK'||(m==='NETWORK'?(on('module_network')||on('module_wifi')):on(keys[m]));
const col=r=>order().filter(m=>groups[page].includes(m)&&isRight(m)===r);
const visiblePages=()=>groups.map((g,i)=>i).filter(i=>i===0||(on('panel_'+i)&&groups[i].some(m=>m!=='CLOCK'&&enabled(m))));
function button(label,fn,disabled=false){const b=document.createElement('button');b.type='button';b.textContent=label;b.disabled=disabled;b.onclick=fn;return b}
function swap(delta){const list=col(isRight(selected)),i=list.indexOf(selected),other=list[i+delta];if(!other)return;const all=order(),a=all.indexOf(selected),b=all.indexOf(other);[all[a],all[b]]=[all[b],all[a]];field('module_order').value=all.join(',');render()}
function sample(m,scenario){
 if(m==='CLOCK')return (scenario==='night'?'19:30':'14:30')+'\nSegunda-feira, 30 de novembro'+(on('show_holidays')?'\nPróximo feriado · 25/12 · Natal':'');
 if(m==='WEATHER')return '26 °C · Parcialmente nublado\nSens. 27° · chuva 30%\nMín. 18° / máx. 29°\nUmidade 65%'+(on('show_uv')?' · UV 5':'')+(on('show_air')?' · AQI 42':'')+(on('show_sun')?'\nSol 05:10 / 18:45':'')+(on('rain_alert')&&scenario==='rain'?'\nPrevisão de chuva forte · 16h':'')+(on('module_radar')?'\n[Abrir radar de chuva]':'');
 if(m==='FORECAST')return on('forecast_alternate')?'PRÓXIMAS HORAS · 15h 26° · 16h 25°\nAlterna para dias após '+val('hourly_seconds')+' s; volta após '+val('daily_seconds')+' s':'PRÓXIMAS HORAS · 15h 26° · 16h 25°\nPRÓXIMOS DIAS · Ter 19°/27° · Qua 20°/28°';
 if(m==='AGENDA'){
  if(scenario==='meeting')return 'REUNIÃO EM ANDAMENTO\nReunião de exemplo'+(on('show_countdown')?'\nTermina em 25 min':'')+(on('meeting_progress')?'\n14:00 – 15:00 · 58%':'');
  if(scenario==='tomorrow')return 'Sem mais reuniões hoje'+(on('agenda_tomorrow')?'\nAMANHÃ · 09:00 · Reunião de exemplo':'');
  return 'PRÓXIMA REUNIÃO\n15:00 · Reunião de exemplo'+(on('show_countdown')?'\nEm 30 min':'');
 }
 if(m==='WORK')return scenario==='night'?'Fora do expediente':'Expediente '+val('work_start').padStart(2,'0')+'h – '+val('work_end').padStart(2,'0')+'h\nTempo restante · exemplo';
 if(m==='NETWORK')return [on('module_network')?'Internet conectada\n24 ms · resposta HTTPS\nQuedas observadas: 0':'',on('module_wifi')?'Wi-Fi · −53 dBm · Excelente':''].filter(Boolean).join('\n');
 return samples[m];
}
function paint(){
 const scenario=by('scenario').value,screen=by('screen'),night=scenario==='night'&&on('night_mode'),rest=scenario==='night'&&on('rest_mode');
 screen.style.setProperty('--accent',night?'#8a9bb3':colors[Number(val('accent'))]||colors[0]);screen.style.setProperty('--panel',night?'#0a0d11':panels[Number(val('surface_theme'))]||panels[0]);
 const head=by('screenHeader');head.replaceChildren();const brand=document.createElement('span');brand.className='brand';brand.textContent='DESKDOCK · '+(scenario==='hot'&&on('thermal_alert')?'Bateria quente':names[page]);head.append(brand);
 const pill=text=>{const el=document.createElement('span');el.className='headpill';el.textContent=text;head.append(el)};
 if(page===0&&on('module_agenda')&&on('module_fx'))pill('US$ 5,4120');
 if(on('module_battery'))pill('85% · '+(scenario==='hot'?Number(val('thermal_threshold'))+1:36)+'°');
 if(on('module_camera'))pill('Câmera');if(on('module_radar')&&!on('module_weather'))pill('Radar');pill('Status');pill('Ajustes');
 const nav=by('miniNav');nav.replaceChildren();visiblePages().forEach(i=>{const b=button(names[i],()=>{page=i;selected=null;render()});b.setAttribute('aria-pressed',String(i===page));nav.append(b)});
 head.hidden=rest;nav.hidden=rest;by('columns').hidden=rest;by('cameraMini').hidden=rest||page!==0||!on('module_camera')||!on('camera_mini');by('restSample').hidden=!rest;
 const focused=page===0&&scenario==='meeting'&&on('adaptive_layout')&&on('module_agenda');
 const columns=by('columns');
 const mid=page===0&&enabled('AGENDA')?['AGENDA']:[];
 const inHeader=page===0&&mid.length&&enabled('FX')?['FX']:[];
 const lists={left:col(false).filter(enabled).filter(m=>!mid.includes(m)&&!inHeader.includes(m)),middle:mid,right:col(true).filter(enabled).filter(m=>!mid.includes(m)&&!inHeader.includes(m))};
 const off=by('offList');off.replaceChildren();
 for(const key of ['left','middle','right']){
  const node=by(key);node.replaceChildren();const list=lists[key];
  node.parentElement.hidden=!list.length;
  if(!list.length)continue;
  list.forEach(m=>{
   const b=button('',()=>{selected=m;render()});b.className='tile'+(m===selected?' selected':'');b.style.fontSize=(14*size(m)/100)+'px';
   const name=document.createElement('b');name.textContent=labels[m];
   const v=document.createElement('span');v.textContent=sample(m,scenario);
   const meta=document.createElement('small');meta.textContent=size(m)+'%';b.append(name,v,meta);
   if((m==='AGENDA'&&scenario==='meeting'&&on('meeting_progress'))||(m==='WORK'&&scenario!=='night')){const bar=document.createElement('div');bar.className='progress';b.append(bar)}
   node.append(b);
  })
 }
 const weights={left:mid.length&&focused?'.8fr':'1fr',middle:focused?'1.55fr':'1.22fr',right:mid.length?'.9fr':'1.06fr'};
 columns.style.gridTemplateColumns=['left','middle','right'].filter(k=>lists[k].length).map(k=>weights[k]).join(' ')||'1fr';
 order().filter(m=>groups[page].includes(m)&&!enabled(m)).forEach(m=>{off.append(button(labels[m]+' · desativado',()=>{selected=m;render()}))});
 const notes=[];
 if(!visiblePages().includes(page))notes.push('Painel oculto no aparelho. Habilite o painel e pelo menos um módulo.');
 if(rest)notes.push('Modo descanso: somente o relógio aparece fora do expediente.');
 notes.push('Brilho simulado: '+val(scenario==='night'?'night_brightness':'day_brightness')+'%.');
 if(page===3&&on('filter_news'))notes.push('Filtro de manchetes policiais e violentas ativo.');
 notes.push(on('rotate_pages')?'Rotação deste painel: '+val('rotate_page_'+page)+' s; pausa em reuniões.':'Rotação manual.');
 if(on('module_camera'))notes.push('Câmera: retorno após '+val('camera_seconds')+' s.');
 if(on('pixel_shift'))notes.push('Proteção contra retenção ativa.');
 if(on('animations'))notes.push('Transições suaves ativas.');
 notes.push(on('weekends_off')?'Segunda a sexta.':'Todos os dias.');
 if(on('holidays_off'))notes.push('Expediente respeita feriados'+(on('sp_holidays')?' nacionais e de SP.': ' nacionais.'));
 else if(on('show_holidays'))notes.push('Feriados exibidos'+(on('sp_holidays')?' com calendário de SP.':'.'));
 if(on('thermal_alert'))notes.push('Alerta térmico a partir de '+val('thermal_threshold')+'°C.');
 by('previewNote').textContent=notes.join(' ');
}
function render(){
 by('tabs').replaceChildren();names.forEach((n,i)=>{const b=button(n,()=>{page=i;selected=null;render()});b.setAttribute('aria-pressed',String(i===page));by('tabs').append(b)});
 paint();const editor=by('editor');editor.replaceChildren();
 if(!selected){editor.textContent='Clique em um módulo acima para editar.';return}
 const title=document.createElement('h2');title.textContent=labels[selected];editor.append(title);
 const list=col(isRight(selected)),i=list.indexOf(selected),actions=document.createElement('div');actions.className='actions';
 actions.append(button('↑ Subir',()=>swap(-1),i<=0),button('↓ Descer',()=>swap(1),i>=list.length-1),button(isRight(selected)?'← Esquerda':'Direita →',()=>{field('right_'+selected).value=isRight(selected)?'0':'1';render()}));editor.append(actions);
 const label=document.createElement('label'),value=document.createElement('span'),range=document.createElement('input');value.textContent='Tamanho do texto: '+size(selected)+'%';range.type='range';range.min=75;range.max=125;range.value=size(selected);range.oninput=()=>{field('size_'+selected).value=range.value;value.textContent='Tamanho do texto: '+range.value+'%';paint()};label.append(value,range);editor.append(label)
}
by('resetLayout').onclick=()=>{field('module_order').value=defaultOrder.join(',');defaultOrder.forEach(m=>{field('right_'+m).value=defaultRight.includes(m)?'1':'0';field('size_'+m).value='100'});selected=null;render()};
by('scenario').onchange=paint;
const settingGroups=[...document.querySelectorAll('.settinggroup')],groupNav=by('groupnav'),search=by('settingSearch');let activeGroup=settingGroups[0]?.dataset.group;
function filterSettings(){const q=search.value.trim().toLocaleLowerCase('pt-BR');settingGroups.forEach(g=>{let matched=0;g.querySelectorAll('.settingrow').forEach(r=>{const ok=!q||r.textContent.toLocaleLowerCase('pt-BR').includes(q);r.hidden=!ok;if(ok)matched++});g.hidden=q?matched===0:g.dataset.group!==activeGroup});groupNav.querySelectorAll('button').forEach(b=>b.setAttribute('aria-pressed',String(!q&&b.textContent===activeGroup)))}
settingGroups.forEach(g=>groupNav.append(button(g.dataset.group,()=>{activeGroup=g.dataset.group;search.value='';filterSettings()})));search.addEventListener('input',filterSettings);filterSettings();
let saving=false;f.addEventListener('submit',e=>{if(saving){e.preventDefault();return}saving=true;by('saveState').textContent='Enviando configurações…';by('saveButton').disabled=true});window.addEventListener('pageshow',()=>{saving=false;by('saveButton').disabled=false;by('saveState').textContent='Pronto para salvar.'});
const contextual={show_uv:0,show_air:0,show_sun:0,rain_alert:0,show_countdown:0,adaptive_layout:0,meeting_progress:0,agenda_tomorrow:0,module_world:1,module_notes:1,module_timer:1,module_network:2,module_wifi:2,module_rss:3,module_football:3,module_tasks:1,module_week:1,module_hydration:1,camera_mini:0,panel_1:1,panel_2:2,panel_3:3,filter_news:3};
f.addEventListener('input',event=>{const k=event.target.name;if(!k)return;if(k in contextual){page=contextual[k];selected=null;if(k==='meeting_progress'||k==='adaptive_layout')by('scenario').value='meeting';if(k==='agenda_tomorrow')by('scenario').value='tomorrow';if(k==='rain_alert')by('scenario').value='rain';render()}else{if(k==='night_mode'||k==='rest_mode'||k==='night_brightness')by('scenario').value='night';if(k==='thermal_alert'||k==='thermal_threshold')by('scenario').value='hot';paint()}});render();
""" }
}
