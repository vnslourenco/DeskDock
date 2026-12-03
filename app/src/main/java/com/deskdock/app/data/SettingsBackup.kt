package com.deskdock.app.data
import android.content.SharedPreferences
import com.deskdock.app.util.DockModule
import com.deskdock.app.util.DashboardLayout
import com.deskdock.app.util.ProductivityLogic
import org.json.JSONObject

data class SettingField(val key:String,val label:String,val default:Any,val min:Int=0,val max:Int=0)
object SettingsBackup {
    private fun b(key:String,label:String,default:Boolean=true)=SettingField(key,label,default)
    private fun n(key:String,label:String,default:Int,min:Int,max:Int)=SettingField(key,label,default,min,max)
    val groups:Map<String,List<SettingField>> = linkedMapOf(
        "Hidratação" to listOf(b("module_hydration","Mostrar hidratação"),n("water_goal","Meta pessoal (ml)",2000,250,6000),b("water_reminders","Lembretes de hidratação",false),n("water_interval","Intervalo dos lembretes (min)",60,15,240)),
        "Energia" to listOf(b("adaptive_brightness","Brilho adaptativo",false),n("brightness_min","Brilho mínimo (%)",10,1,100),n("brightness_max","Brilho máximo (%)",65,1,100),b("thermal_protection","Proteção térmica automática")),
        "Painéis" to listOf(b("panel_1","Produtividade"),b("panel_2","Rede"),b("panel_3","Notícias e futebol")),
        "Módulos" to listOf(b("module_weather","Clima"),b("module_agenda","Agenda"),b("module_battery","Bateria"),b("module_camera","Câmeras"),b("camera_mini","Miniatura ao vivo no painel principal",false),b("module_fx","Dólar"),b("module_timer","Temporizador"),b("module_radar","Radar"),b("show_holidays","Feriados")),
        "Aparência" to listOf(b("night_mode","Modo noturno"),b("rest_mode","Modo descanso",false),b("pixel_shift","Proteção contra retenção"),b("animations","Animações"),n("accent","Cor (0 azul aço, 1 azul vivo, 2 âmbar, 3 lavanda, 4 coral, 5 cinza)",0,0,5),n("surface_theme","Tema (0 grafite, 1 neutro, 2 meia-noite)",0,0,2),n("day_brightness","Brilho diurno (%)",65,5,100),n("night_brightness","Brilho noturno (%)",15,1,100)),
        "Agenda e clima" to listOf(b("show_countdown","Contagem regressiva"),b("adaptive_layout","Layout adaptativo"),b("meeting_progress","Progresso da reunião"),b("agenda_tomorrow","Agenda de amanhã"),b("show_air","Qualidade do ar"),b("show_uv","UV"),b("show_sun","Nascer/pôr do sol"),b("rain_alert","Previsão de chuva forte"),b("nowcast_alert","Aviso de chuva na próxima hora (radar)"),b("forecast_alternate","Alternar previsão",false),n("hourly_seconds","Intervalo previsão horária",60,10,300),n("daily_seconds","Intervalo previsão diária",30,10,300)),
        "Expediente" to listOf(n("work_start","Início (hora)",ProductivityLogic.DEFAULT_START,0,23),n("work_end","Fim (hora)",ProductivityLogic.DEFAULT_END,0,23),b("weekends_off","Descansar fins de semana",ProductivityLogic.DEFAULT_WEEKENDS_OFF),b("holidays_off","Respeitar feriados",false),b("sp_holidays","Feriados de São Paulo",false),b("thermal_alert","Alerta térmico"),n("thermal_threshold","Temperatura de alerta (°C)",42,35,50),n("camera_seconds","Tempo da câmera (segundos)",30,10,300)),
        "Modo fim de semana" to (listOf(b("weekend_mode","Ativar aos sábados e domingos",false))+DockModule.entries.filter{it!=DockModule.CLOCK}.map{b("weekend_"+it.name,it.title,it in DockSettings().weekendModules)}),
        "Protetor de tela" to listOf(b("screen_saver","Relógio em repouso",false),n("saver_minutes","Inatividade (minutos)",5,1,120)),
        "Resumo matinal" to listOf(b("morning_brief","Mostrar ao iniciar expediente"),b("evening_brief","Resumo no fim do expediente"),n("brief_seconds","Duração do resumo (segundos)",90,15,300)),
        "Navegação" to (listOf(b("swipe_pages","Deslizar entre painéis"))+(0..3).map{n("rotate_page_"+it,ProductivityLogic.names[it]+" (segundos)",30,10,300)}),
        "Produtividade" to listOf(b("module_tasks","Quadro de tarefas"),b("module_week","Agenda semanal"),b("rotate_pages","Rotação automática",false),n("rotate_seconds","Intervalo de rotação (segundos)",30,10,300),b("module_world","Relógios internacionais"),b("module_notes","Anotações e lembretes"),b("module_work","Tempo de expediente"),b("module_network","Monitoramento de internet"),b("module_wifi","Sinal Wi-Fi"),b("module_rss","Notícias RSS",ProductivityLogic.DEFAULT_INFO),b("filter_news","Ocultar notícias policiais e violentas"),b("football_alerts","Notificações do Corinthians (início, gols e fim)"),b("module_football","Futebol",ProductivityLogic.DEFAULT_INFO)),
        "Posição e tamanho" to DockModule.entries.flatMap { listOf(b("right_"+it.name,it.title+" à direita",it in DashboardLayout.defaultRight),n("size_"+it.name,it.title+" (%)",100,75,125)) }
    )
    val fields=groups.values.flatten()
    fun value(p:SharedPreferences,f:SettingField):Any=if(f.key.startsWith("rotate_page_"))p.getInt(f.key,p.getInt("rotate_seconds",30)).coerceIn(10,300) else when(val d=f.default){is Boolean -> runCatching{p.getBoolean(f.key,d)}.getOrDefault(d);is Int->runCatching{p.getInt(f.key,d)}.getOrDefault(d).coerceIn(f.min,f.max);else->d}
    fun fingerprint(p:SharedPreferences):String=java.security.MessageDigest.getInstance("SHA-256").digest(snapshot(p).toString().toByteArray(Charsets.UTF_8)).joinToString(""){String.format(java.util.Locale.ROOT,"%02x",it.toInt() and 255)}
    fun formValues(data:Map<String,String>):Map<String,Any> {
        val json=linkedMapOf<String,Any>()
        fields.forEach{f->when(f.default){
            is Boolean->{val v=data[f.key];require(v==null || v=="0" || v=="1"){"Campo inválido: "+f.label};json.put(f.key,v=="1")}
            is Int->{val v=data[f.key]?.toIntOrNull();require(v!=null && v in f.min..f.max){"Campo inválido: "+f.label+" ("+f.min+" a "+f.max+")"};json.put(f.key,v)}
        }}
        val raw=data["module_order"] ?: throw IllegalArgumentException("Ordem dos módulos ausente.")
        val parts=raw.split(",")
        require(raw.length<=256 && parts.distinct().size==parts.size && parts.all{part->DockModule.entries.any{it.name==part}}){"Ordem dos módulos inválida."}
        json["module_order"]=DashboardLayout.order(raw).joinToString(","){it.name}
        return json
    }
    fun fromForm(data:Map<String,String>):JSONObject=validate(JSONObject(formValues(data)))
    fun order(p:SharedPreferences)=DashboardLayout.order(runCatching{p.getString("module_order",null)}.getOrNull()).joinToString(","){it.name}
    fun snapshot(p:SharedPreferences):JSONObject=JSONObject().apply {
        fields.forEach{put(it.key,value(p,it))}
        put("module_order",order(p))
    }
    fun encode(p:SharedPreferences):String=JSONObject().put("format","DeskDock-settings").put("schema",1).put("settings",snapshot(p)).toString(2)
    fun decode(raw:String):JSONObject {
        val j=JSONObject(raw)
        require(j.optString("format")=="DeskDock-settings" && j.optInt("schema")==1)
        return validate(j.getJSONObject("settings"))
    }
    fun validate(input:JSONObject):JSONObject=JSONObject().apply {
        fields.forEach{f->if(input.has(f.key)){
            val v=input.get(f.key)
            when(f.default){
                is Boolean -> {require(v is Boolean);put(f.key,v)}
                is Int -> {require(v is Int && v in f.min..f.max);put(f.key,v)}
            }
        }}
        if(input.has("module_order")){
            val raw=input.getString("module_order");require(raw.length<=256)
            val parts=raw.split(",")
            require(parts.distinct().size==parts.size && parts.all{part->DockModule.entries.any{it.name==part}})
            put("module_order",DashboardLayout.order(raw).joinToString(","){it.name})
        }
        require(length()>0)
    }
    fun apply(p:SharedPreferences,input:JSONObject):Boolean {
        val safe=validate(input);val edit=p.edit()
        fields.forEach{f->if(safe.has(f.key))when(f.default){
            is Boolean -> edit.putBoolean(f.key,safe.getBoolean(f.key))
            is Int -> edit.putInt(f.key,safe.getInt(f.key))
        }}
        if(safe.has("module_order"))edit.putString("module_order",safe.getString("module_order"))
        return edit.commit()
    }
}
