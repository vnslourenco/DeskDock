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

/** Explicit, short-lived local session. Non-sensitive settings only; every write needs phone approval. */
class LocalConfigServer(private val ip:InetAddress,private val prefs:SharedPreferences,private val propose:(JSONObject)->Boolean):Closeable {
    private val server=ServerSocket().also{ socket ->
        try{socket.reuseAddress=true;socket.bind(InetSocketAddress(ip,LocalConfigHttp.PORT),8);socket.soTimeout=1000}
        catch(e:IOException){runCatching{socket.close()};throw e}
    }
    private val token=String.format(Locale.ROOT,"%08d",SecureRandom().nextInt(100_000_000))
    private val nonce=ByteArray(16).also{SecureRandom().nextBytes(it)}.joinToString(""){String.format(Locale.ROOT,"%02x",it.toInt() and 255)}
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
    private fun page(content:String)="""<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>DeskDock</title>
<style>
*{box-sizing:border-box}body{font:15px system-ui;margin:0;padding:24px;color:#e8eef5;background:#10151d}main{max-width:1440px;margin:auto}h1{font-size:26px;margin:0 0 6px}h2{font-size:18px;margin:0 0 10px}p,small{color:#b2bfce;line-height:1.5}form{margin-top:18px}fieldset{border:1px solid #394553;border-radius:10px;padding:16px;margin:0 0 12px;min-width:0}legend{color:#c6d8ee;font-weight:650}label{display:flex;justify-content:space-between;align-items:center;gap:12px;margin:10px 0}input,button,select{font:inherit;padding:8px;border-radius:6px;border:1px solid #455568;background:#202936;color:#edf3fc}input[type=checkbox],input[type=range]{accent-color:#86b8ff}input[type=number]{width:80px}button{cursor:pointer}button:disabled{opacity:.35;cursor:default}button.primary{background:#86b8ff;color:#101927;border:0;font-weight:700}a{color:#86b8ff}.workspace{display:grid;grid-template-columns:minmax(320px,1.1fr) minmax(350px,1fr);gap:20px;align-items:start}.preview{position:sticky;top:16px;background:#151d28;border:1px solid #394553;border-radius:12px;padding:16px}.tabs,.actions{display:flex;gap:6px;flex-wrap:wrap;margin:10px 0}.tabs button[aria-pressed=true]{border-color:#86b8ff;background:#294368}.screen{background:#050608;border:4px solid #414958;border-radius:12px;padding:12px;min-height:240px}.screenhead{font-weight:650;letter-spacing:2px;font-size:11px;color:var(--accent,#94b4dc);margin-bottom:12px}.columns{display:grid;grid-template-columns:1fr 1fr;gap:10px}.col{min-width:0}.coltitle{font-size:10px;color:#a8b4c4;letter-spacing:1px;margin:0 0 7px}.tile{display:block;width:100%;text-align:left;padding:10px;margin:0 0 7px;background:var(--panel,#10161e);border:1px solid #354454;overflow-wrap:anywhere}.tile.selected{border:2px solid #86b8ff;padding:9px}.tile.off{opacity:.42}.tile b{display:block;color:var(--accent,#94b4dc);font-size:.8em;margin-bottom:5px}.tile span{display:block;font-size:1.1em;color:#ecf1f8}.tile small{font-size:.7em}.empty{padding:12px;color:#8996a6;font-size:12px;border:1px dashed #46515e}.editor{margin:12px 0 0;padding-top:10px;border-top:1px solid #394553}.editor label{justify-content:flex-start}.savebar{margin-top:10px;padding:12px 0}.savebar button{width:100%}details{margin-bottom:12px}summary{cursor:pointer;color:#c6d8ee;font-weight:650;padding:10px} @media(max-width:860px){.workspace{grid-template-columns:1fr}.preview{position:static;grid-row:1}body{padding:12px}}
</style></head><body><main><h1>DeskDock · Configuração local</h1>"""+content+"</main></body></html>"
    private fun response(socket:Socket,status:String,body:String){
        val data=page(body).toByteArray(Charsets.UTF_8)
        val output=socket.getOutputStream()
        output.write(("HTTP/1.1 "+status+"\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+data.size+"\r\nConnection: close\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\nReferrer-Policy: same-origin\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; script-src 'nonce-"+nonce+"'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'\r\n\r\n").toByteArray(Charsets.US_ASCII))
        output.write(data);output.flush()
    }
    private fun form():String=buildString{
        append("<p>Altere o painel pelo computador. A prévia é ilustrativa e não exibe sua agenda ou credenciais. Confirme no celular para salvar.</p><form id='settings' method='post' action='/save'><input type='hidden' name='code' value='"+token+"'><input type='hidden' name='module_order' value='"+html(SettingsBackup.order(prefs))+"'>")
        append("<div class='workspace'><div class='fields'>")
        SettingsBackup.groups.filterKeys{it!="Posição e tamanho"}.forEach{(group,fields)->
            append("<fieldset><legend>"+html(group)+"</legend>")
            fields.forEach{f->
                val value=SettingsBackup.value(prefs,f)
                append("<label>"+html(f.label)+" ")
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
        append("</div><aside class='preview'><h2>Prévia dos painéis</h2><small>Dados de exemplo. Selecione um módulo para editar sua posição e tamanho. As proporções reais variam com o dispositivo e as reuniões.</small><div class='tabs' id='tabs'></div><div class='screen' id='screen'><div class='screenhead'>DESKDOCK · <span id='pageName'></span></div><div class='columns'><div class='col'><p class='coltitle'>ESQUERDA</p><div id='left'></div></div><div class='col'><p class='coltitle'>DIREITA</p><div id='right'></div></div></div></div><div class='editor' id='editor'></div><small>Relógio e expediente compartilham posição e tamanho entre os painéis. Módulos desativados aparecem esmaecidos para facilitar a organização.</small><div class='savebar'><button class='primary' type='submit'>Enviar para aprovação no celular</button></div><button type='button' id='resetLayout'>Restaurar layout padrão</button><noscript><p>Ative JavaScript para editar a prévia.</p></noscript></aside></div></form>")
        val modules=JSONObject().apply{DockModule.entries.forEach{put(it.name,it.title)}}
        val groups=org.json.JSONArray().apply{ProductivityLogic.groups.forEach{g->put(org.json.JSONArray(g.map{it.name}))}}
        val names=org.json.JSONArray(ProductivityLogic.names)
        val defaults=org.json.JSONArray(DashboardLayout.defaultOrder.map{it.name})
        val defaultRight=org.json.JSONArray(DashboardLayout.defaultRight.map{it.name})
        append("<script nonce='"+nonce+"'>const labels="+modules+";const groups="+groups+";const names="+names+";const defaultOrder="+defaults+";const defaultRight="+defaultRight+";")
        append(PREVIEW_SCRIPT)
        append("</script>")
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
    companion object { private val PREVIEW_SCRIPT = """
const f=document.getElementById('settings'), by=id=>document.getElementById(id), field=k=>f.elements.namedItem(k);
let page=0, selected=null;
const samples={CLOCK:'14:30',WEATHER:'26 °C · Parcialmente nublado',FORECAST:'15h 26° · 16h 25° · 17h 24°',AGENDA:'Próxima reunião · 15:00',FX:'R$ 5,5000',TIMER:'00:05:00',WORLD:'São Paulo 14:30 · Moscou 20:30',NOTES:'Lembrete de exemplo',WORK:'Expediente até 17:00',NETWORK:'Internet · 24 ms · Wi-Fi',RSS:'Manchetes das fontes cadastradas',FOOTBALL:'Último resultado · próximo jogo'};
const keys={WEATHER:'module_weather',FORECAST:'module_weather',AGENDA:'module_agenda',FX:'module_fx',TIMER:'module_timer',WORLD:'module_world',NOTES:'module_notes',WORK:'module_work',RSS:'module_rss',FOOTBALL:'module_football'};
const colors=['#94b4dc','#76b0f7','#e5b371','#c1a9f7','#ee989d','#e0e5eb'], panels=['#10161e','#151517','#0c0f14'];
const order=()=>field('module_order').value.split(',');const isRight=m=>field('right_'+m).value==='1';const size=m=>Number(field('size_'+m).value);
const enabled=m=>m==='CLOCK'||(m==='NETWORK'?(field('module_network').checked||field('module_wifi').checked):!!field(keys[m])?.checked);
const col=r=>order().filter(m=>groups[page].includes(m)&&isRight(m)===r);
function button(label,fn,disabled=false){const b=document.createElement('button');b.type='button';b.textContent=label;b.disabled=disabled;b.onclick=fn;return b}
function swap(delta){const list=col(isRight(selected)),i=list.indexOf(selected),other=list[i+delta];if(!other)return;const all=order(),a=all.indexOf(selected),b=all.indexOf(other);[all[a],all[b]]=[all[b],all[a]];field('module_order').value=all.join(',');render()}
function paint(){
 const screen=by('screen');screen.style.setProperty('--accent',colors[Number(field('accent').value)]||colors[0]);screen.style.setProperty('--panel',panels[Number(field('surface_theme').value)]||panels[0]);
 by('pageName').textContent=names[page].toUpperCase();
 for(const r of [false,true]){
  const node=by(r?'right':'left');node.replaceChildren();const list=col(r);
  if(!list.length){const e=document.createElement('div');e.className='empty';e.textContent='Coluna vazia';node.append(e)}
  list.forEach(m=>{
   const b=button('',()=>{selected=m;render()});b.className='tile'+(m===selected?' selected':'')+(enabled(m)?'':' off');b.style.fontSize=(14*size(m)/100)+'px';
   const name=document.createElement('b');name.textContent=labels[m];
   const v=document.createElement('span');v.textContent=m==='WORK'?'Expediente '+field('work_start').value.padStart(2,'0')+'h – '+field('work_end').value.padStart(2,'0')+'h':samples[m];
   const meta=document.createElement('small');meta.textContent=size(m)+'%'+(enabled(m)?'':' · desativado');b.append(name,v,meta);node.append(b);
  })
 }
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
f.addEventListener('input',event=>{if(event.target.name)paint()});render();
""" }
}
