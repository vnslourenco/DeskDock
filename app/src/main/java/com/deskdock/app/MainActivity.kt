package com.deskdock.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.graphics.Bitmap
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.collect
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.*
import com.deskdock.app.data.DashboardController
import com.deskdock.app.data.DockSettings
import com.deskdock.app.data.CameraStore
import com.deskdock.app.data.CameraConfig
import com.deskdock.app.data.DockAutomation
import com.deskdock.app.data.RadarRepository
import com.deskdock.app.model.DashboardState
import com.deskdock.app.util.WorkSchedule
import com.deskdock.app.util.ExtraLogic
import java.time.ZonedDateTime
import com.deskdock.app.model.ServiceStatus
import com.deskdock.app.ui.CameraSession
import com.deskdock.app.ui.DockView
import com.deskdock.app.util.Agenda
import com.deskdock.app.util.DockModule
import com.deskdock.app.util.DashboardLayout
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("deskdock", MODE_PRIVATE) }
    private lateinit var settings: DockSettings
    private lateinit var controller: DashboardController
    private lateinit var dashboard: DockView
    private lateinit var camera: CameraSession
    private var uiScope: CoroutineScope? = null
    private var forecastJob: Job? = null
    private var lastBrightness = -1f
    private var radarDialog:AlertDialog?=null
    private val cameraStore by lazy{CameraStore(prefs)}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settings = DockSettings.read(prefs)
        if(intent.getBooleanExtra("scheduled_launch",false) && Build.VERSION.SDK_INT>=27) setTurnScreenOn(true)
        controller = DashboardController(applicationContext)
        dashboard = DockView(this).apply {
            onRefreshRequested = { controller.refreshAll() }
            onSettingsRequested = { settingsMenu() }
            onCameraRequested = { openCamera() }
            onDiagnosticsRequested = { diagnostics() }
            onRadarRequested = { showRadar() }
            onTimerRequested = { timerMenu() }
            onHolidaysRequested = { holidayCalendar() }
        }
        camera = CameraSession(this) { controller.camera(it) }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(dashboard, FrameLayout.LayoutParams(-1,-1))
            addView(camera, FrameLayout.LayoutParams(-1,-1))
        }
        setContentView(root)
        enterImmersive()
        requestNeededPermissions()
    }
    override fun onNewIntent(intent:Intent) {
        super.onNewIntent(intent); setIntent(intent)
        if(intent.getBooleanExtra("scheduled_launch",false) && Build.VERSION.SDK_INT>=27) setTurnScreenOn(true)
    }
    override fun onResume() {
        super.onResume()
        enterImmersive()
        settings = DockSettings.read(prefs)
        controller.start()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        uiScope = s
        s.launch { controller.state.collect { state -> dashboard.render(state,settings); brightness(state.now); checkAlerts(state) } }
        s.launch { while(isActive) { updateTimer(); delay(if(prefs.getLong("timer_end",0)>0) 1000L else 5000L) } }
        DockAutomation.scheduleWake(this)
        val timerEnd=prefs.getLong("timer_end",0); if(timerEnd>System.currentTimeMillis()) DockAutomation.scheduleTimer(this,timerEnd) else DockAutomation.finishTimer(this)
        s.launch { while(isActive) { delay(90_000L); dashboard.shiftForBurnInProtection(settings.shift) } }
        restartForecast()
    }
    override fun onPause() {
        radarDialog?.dismiss(); radarDialog=null
        camera.stopSession()
        uiScope?.cancel(); uiScope = null; forecastJob = null
        controller.stop()
        super.onPause()
    }
    override fun onDestroy() {
        camera.stopSession(); super.onDestroy()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if(hasFocus) enterImmersive() }
    @Deprecated("Legacy back handling for Android 8 compatibility")
    override fun onBackPressed() { if(camera.isOpen()) camera.stopSession() else super.onBackPressed() }
    private fun brightness(now: Long) {
        val time=Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        val working=settings.working(time)
        val sleeping=settings.sleep && !working
        if(sleeping) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if(camera.isOpen()) camera.stopSession()
            if(settings.forceLock && DockAutomation.adminEnabled(this)) {
                val marker=time.toLocalDate().toString()+":"+settings.start+":"+settings.end
                if(prefs.getString("last_auto_lock","")!=marker && hasWindowFocus()) {
                    prefs.edit().putString("last_auto_lock",marker).apply()
                    runCatching{getSystemService(DevicePolicyManager::class.java)?.lockNow()}
                }
            }
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if(working && prefs.contains("last_auto_lock")) prefs.edit().remove("last_auto_lock").apply()
        }
        val value = if(sleeping) -1f else (if(working) settings.dayBrightness else settings.nightBrightness)/100f
        if (value != lastBrightness || window.attributes.screenBrightness!=value) { lastBrightness = value; window.attributes = window.attributes.apply { screenBrightness = value } }
    }
    private fun restartForecast() {
        forecastJob?.cancel(); dashboard.toggleForecast(false)
        if(settings.alternate) forecastJob = uiScope?.launch {
            while(isActive) {
                delay(settings.hourlySeconds*1000L); dashboard.toggleForecast(true)
                delay(settings.dailySeconds*1000L); dashboard.toggleForecast(false)
            }
        }
    }
    private fun applySettings() {
        settings = DockSettings.read(prefs)
        dashboard.render(controller.state.value,settings,true)
        if(!settings.shift) dashboard.shiftForBurnInProtection(false)
        brightness(System.currentTimeMillis()); restartForecast(); DockAutomation.scheduleWake(this)
        if(settings.fx) controller.refreshExchange()
    }
    private fun openCamera() {
        val cameras=cameraStore.load()
        when(cameras.size) {
            0 -> editCamera(null)
            1 -> camera.open(cameras[0].url,settings.cameraSeconds)
            else -> AlertDialog.Builder(this).setTitle("Selecionar câmera").setItems(cameras.map{it.name}.toTypedArray()){_,index->
                camera.open(cameras[index].url,settings.cameraSeconds)
            }.setNegativeButton("Cancelar",null).show()
        }
    }
    private fun cameraConfig() {
        val cameras=cameraStore.load()
        AlertDialog.Builder(this).setTitle("Gerenciar câmeras")
            .setItems((cameras.map{it.name}+"Adicionar câmera").toTypedArray()){_,index->editCamera(index.takeIf{it<cameras.size})}
            .setNegativeButton("Fechar",null).show()
    }
    private fun editCamera(index:Int?) {
        val list=cameraStore.load().toMutableList()
        val old=index?.let{list.getOrNull(it)}
        val name=EditText(this).apply{hint="Nome (ex.: Rua)";setSingleLine();setText(old?.name.orEmpty())}
        val url=EditText(this).apply{hint="rtsp://…"; inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI;setText(old?.url.orEmpty())}
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8);addView(name);addView(url)}
        val builder=AlertDialog.Builder(this).setTitle(if(old==null)"Adicionar câmera" else "Editar câmera")
            .setMessage("O endereço e as credenciais ficam neste aparelho.").setView(body)
            .setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null)
        if(old!=null) builder.setNeutralButton("Excluir"){_,_->
            AlertDialog.Builder(this).setTitle("Excluir "+old.name+"?").setPositiveButton("Excluir"){_,_->camera.stopSession();list.removeAt(index!!);cameraStore.save(list)}.setNegativeButton("Cancelar",null).show()
        }
        val dialog=builder.create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val n=name.text.toString().trim();val u=url.text.toString().trim()
            if(n.isBlank())name.error="Informe um nome"
            else if(!CameraStore.valid(u))url.error="Informe uma URL RTSP válida"
            else {
                val config=CameraConfig(n,u)
                if(index==null)list.add(config) else list[index]=config
                camera.stopSession();cameraStore.save(list);dialog.dismiss()
            }
        }}
        dialog.show()
    }
    private fun updateTimer() {
        val end=prefs.getLong("timer_end",0); val paused=prefs.getLong("timer_paused",0)
        if(end>0 && end<=System.currentTimeMillis()) DockAutomation.finishTimer(this)
        val remaining=ExtraLogic.secondsLeft(prefs.getLong("timer_end",0),System.currentTimeMillis())
        val value=when{
            remaining>0 -> ExtraLogic.timerLabel(remaining)
            paused>0 -> ExtraLogic.timerLabel(paused)+" · pausado"
            prefs.getBoolean("timer_finished",false) -> "Tempo encerrado"
            else -> "Pronto · toque para iniciar"
        }
        dashboard.updateTimer(value)
    }
    private fun timerMenu() {
        val end=prefs.getLong("timer_end",0);val paused=prefs.getLong("timer_paused",0)
        if(end>System.currentTimeMillis() || paused>0) {
            val options=if(paused>0) arrayOf("Continuar","Cancelar temporizador","Novo temporizador") else arrayOf("Pausar","Cancelar temporizador","Novo temporizador")
            AlertDialog.Builder(this).setTitle("Temporizador").setItems(options){_,i->
                when(i){
                    0 -> if(paused>0)DockAutomation.setTimer(this,paused) else {
                        prefs.edit().putLong("timer_paused",ExtraLogic.secondsLeft(end,System.currentTimeMillis())).putLong("timer_end",0).apply()
                        DockAutomation.scheduleTimer(this,null)
                    }
                    1 -> {prefs.edit().putLong("timer_end",0).putLong("timer_paused",0).putBoolean("timer_finished",false).apply();DockAutomation.scheduleTimer(this,null)}
                    2 -> newTimer()
                }
                updateTimer()
            }.setNegativeButton("Fechar",null).show()
        } else newTimer()
    }
    private fun newTimer() {
        val minutes=EditText(this).apply{inputType=InputType.TYPE_CLASS_NUMBER;hint="Minutos (0–1440)";setText("5")}
        val seconds=EditText(this).apply{inputType=InputType.TYPE_CLASS_NUMBER;hint="Segundos (0–59)";setText("0")}
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8);addView(TextView(this@MainActivity).apply{text="Minutos"});addView(minutes);addView(TextView(this@MainActivity).apply{text="Segundos"});addView(seconds)}
        val dialog=AlertDialog.Builder(this).setTitle("Novo temporizador").setView(box).setPositiveButton("Iniciar",null).setNegativeButton("Cancelar",null).create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val m=minutes.text.toString().toLongOrNull(); val sec=seconds.text.toString().toLongOrNull()
            if(m==null || m !in 0L..1440L)minutes.error="0 a 1440"
            else if(sec==null || sec !in 0L..59L || m*60+sec==0L)seconds.error="Informe uma duração válida"
            else {DockAutomation.setTimer(this,m*60+sec);updateTimer();dialog.dismiss();requestNotificationPermission()}
        }}
        dialog.show()
    }
    private fun holidayCalendar() {
        val year=ZonedDateTime.now().year
        val list=WorkSchedule.holidays(year,settings.spHolidays)+WorkSchedule.holidays(year+1,settings.spHolidays)
        val fmt=DateTimeFormatter.ofPattern("dd/MM/yyyy · EEE",java.util.Locale("pt","BR"))
        val body=TextView(this).apply{text=list.joinToString("\n\n"){it.date.format(fmt)+" · "+it.name};setPadding(24,8,24,8);textSize=16f}
        AlertDialog.Builder(this).setTitle("Feriados · "+(if(settings.spHolidays)"Brasil + São Paulo/SP" else "Brasil"))
            .setView(ScrollView(this).apply{addView(body)})
            .setNegativeButton("Fechar",null).show()
    }
    private fun showRadar() {
        val scope=uiScope ?: return
        val state=controller.state.value
        val lat=state.latitude ?: -23.5505;val lon=state.longitude ?: -46.6333
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setBackgroundColor(Color.BLACK)}
        val caption=TextView(this).apply{setTextColor(Color.WHITE);gravity=Gravity.CENTER;text="Carregando radar…"}
        val image=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="Mapa de chuva com sua posição marcada"}
        val controls=LinearLayout(this).apply{gravity=Gravity.CENTER}
        val credit=TextView(this).apply{setTextColor(Color.LTGRAY);text="Weather data by RainViewer · © OpenStreetMap contributors";gravity=Gravity.CENTER;setOnClickListener{runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.rainviewer.com/")))}}}
        body.addView(caption,LinearLayout.LayoutParams(-1,-2))
        body.addView(image,LinearLayout.LayoutParams(-1,0,1f))
        body.addView(credit,LinearLayout.LayoutParams(-1,-2));body.addView(controls,LinearLayout.LayoutParams(-1,-2))
        val dialog=AlertDialog.Builder(this).setView(body).create()
        var job:Job?=null;var bitmap:Bitmap?=null;var zoom=7
        fun fetch(){
            job?.cancel();caption.text="Carregando observação de radar…"
            job=scope.launch {
                try {
                    val requestedZoom=zoom
                    val frame=withContext(Dispatchers.IO){RadarRepository(applicationContext).latest(lat,lon,requestedZoom)}
                    if(!dialog.isShowing){frame.bitmap.recycle();return@launch}
                    image.setImageBitmap(frame.bitmap);bitmap?.recycle();bitmap=frame.bitmap
                    val stamp=Instant.ofEpochMilli(frame.time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))
                    caption.text="Radar observado · "+stamp+" · "+(if(state.latitude==null)"São Paulo padrão" else state.location)+" · cobertura variável"
                } catch(e:CancellationException){throw e}
                catch(_:Exception){caption.text=if(bitmap==null)"Radar indisponível · tente atualizar" else "Falha ao atualizar · imagem anterior"}
            }
        }
        controls.addView(Button(this).apply{text="Região";setOnClickListener{zoom=6;fetch()}})
        controls.addView(Button(this).apply{text="Mais perto";setOnClickListener{zoom=7;fetch()}})
        controls.addView(Button(this).apply{text="Atualizar";setOnClickListener{fetch()}})
        controls.addView(Button(this).apply{text="Fechar";setOnClickListener{dialog.dismiss()}})
        dialog.setOnDismissListener{job?.cancel();image.setImageDrawable(null);bitmap?.recycle();bitmap=null;if(radarDialog===dialog)radarDialog=null}
        radarDialog=dialog
        dialog.show();dialog.window?.setLayout(-1,-1);fetch()
    }
    private fun checkAlerts(s:DashboardState) {
        val temp=s.battery.temperatureC
        if(settings.thermalAlert && temp!=null && temp>=settings.thermalThreshold) {
            if(!prefs.getBoolean("thermal_notified",false)) {
                prefs.edit().putBoolean("thermal_notified",true).apply()
                DockAutomation.notify(this,53,"Bateria quente","Temperatura: "+temp+" °C. Verifique a ventilação e o carregamento.")
            }
        } else if((temp!=null && temp<settings.thermalThreshold-2) || !settings.thermalAlert) prefs.edit().remove("thermal_notified").apply()
        val w=s.weather
        if(settings.rainAlert && w!=null && s.weatherStatus.error==null && s.now-w.updatedAtMillis<45*60_000L) {
            val rain=ExtraLogic.heavyRain(w.hourly,s.now)
            val at=rain?.atMillis
            if(rain!=null && at!=null && prefs.getLong("last_rain_alert",0)!=at) {
                prefs.edit().putLong("last_rain_alert",at).apply()
                DockAutomation.notify(this,54,"Previsão de chuva forte / trovoadas","Possibilidade às "+rain.hour+". Previsão Open-Meteo, não é alerta oficial.")
            }
        }
    }
    private fun requestNotificationPermission() {
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),43)
    }
    private fun automationPermissions() {
        val options=arrayOf("Permitir notificações","Permitir alarmes exatos (Android 12+)","Autorizar bloqueio da tela (administrador)","Revogar administração","Autorizar abertura automática (Android 10+)")
        AlertDialog.Builder(this).setTitle("Permissões de automação").setItems(options){_,i->
            when(i){
                0 -> if(Build.VERSION.SDK_INT>=33)requestNotificationPermission() else runCatching{startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))}
                1 -> if(Build.VERSION.SDK_INT>=31 && !DockAutomation.exactAllowed(this))runCatching{startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+packageName)))}
                2 -> if(!DockAutomation.adminEnabled(this))startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,DockAutomation.admin(this)).putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,"Permite somente bloquear a tela fora do expediente. Não desbloqueia o aparelho."))
                3 -> {runCatching{getSystemService(DevicePolicyManager::class.java)?.removeActiveAdmin(DockAutomation.admin(this))};prefs.edit().putBoolean("force_lock",false).apply();applySettings()}
                4 -> AlertDialog.Builder(this).setTitle("Abertura automática").setMessage("O Android pode impedir a abertura do painel após reiniciar ou despertar. A permissão opcional de exibição sobre outros apps autoriza essa abertura. O DeskDock não cria janelas sobre outros aplicativos e não desbloqueia a tela.").setPositiveButton("Abrir permissões"){_,_->runCatching{startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+packageName)))}}.setNegativeButton("Cancelar",null).show()
            }
        }.setNegativeButton("Fechar",null).show()
    }
    private fun settingsMenu() {
        val categories = arrayOf("Módulos do painel","Aparência e horário","Agenda e clima","Câmeras RTSP","Diagnóstico e permissões","Posição e tamanho dos módulos","Automação e energia","Feriados","Permissões de automação")
        AlertDialog.Builder(this).setTitle("Configurações · DeskDock")
            .setItems(categories) { _, which -> when(which) {
                0 -> form(categories[0]) { check("Clima","module_weather",true); check("Agenda","module_agenda",true); check("Bateria","module_battery",true); check("Câmera","module_camera",true); check("Dólar","module_fx",true); check("Temporizador","module_timer",true); check("Radar de chuva","module_radar",true); check("Feriados","show_holidays",true) }
                1 -> form(categories[1]) {
                    check("Modo noturno automático","night_mode",true)
                    check("Descanso fora do expediente","rest_mode",false)
                    check("Deslocamento contra retenção","pixel_shift",true)
                    number("Início do expediente (0–23)","work_start",8,0,23)
                    number("Fim do expediente (0–23)","work_end",18,0,23)
                    number("Brilho de dia (%)","day_brightness",65,5,100)
                    number("Brilho fora do expediente (%)","night_brightness",15,1,100)
                    choice("Cor de destaque","accent",arrayOf("Verde água","Azul","Âmbar","Lavanda","Coral","Monocromático"))
                    choice("Tema dos painéis","surface_theme",arrayOf("Grafite azulado","Neutro","Meia-noite"))
                    check("Animações suaves","animations",true)
                }
                2 -> form(categories[2]) {
                    check("Contagem regressiva","show_countdown",true)
                    check("Dashboard adaptativo (reuniões)","adaptive_layout",true)
                    check("Barra de progresso da reunião","meeting_progress",true)
                    check("Mostrar agenda de amanhã","agenda_tomorrow",true)
                    check("Aviso de previsão de chuva forte","rain_alert",true)
                    check("Qualidade do ar","show_air",true)
                    check("Índice UV","show_uv",true)
                    check("Nascer e pôr do sol","show_sun",true)
                    check("Alternar previsões automaticamente","forecast_alternate",false)
                    number("Previsão horária (segundos)","hourly_seconds",60,10,300)
                    number("Previsão diária (segundos)","daily_seconds",30,10,300)
                }
                3 -> AlertDialog.Builder(this).setTitle("Câmera RTSP").setItems(arrayOf("Gerenciar câmeras","Tempo de exibição")) { _, item ->
                    if(item == 0) cameraConfig() else form("Tempo de exibição") { number("Retorno ao painel (segundos)","camera_seconds",30,10,300) }
                }.setNegativeButton("Fechar",null).show()
                4 -> diagnostics()
                5 -> layoutSettings()
                6 -> form(categories[6]) {
                    check("Iniciar após reiniciar (requer permissão no Android 10+)","start_on_boot",false)
                    check("Permitir que a tela apague fora do expediente","sleep_screen",false)
                    check("Bloquear imediatamente (requer administrador; exige desbloqueio)","force_lock",false)
                    check("Acordar tela no início do expediente","wake_screen",false)
                    check("Não trabalhar aos sábados e domingos","weekends_off",false)
                    check("Respeitar feriados no expediente","holidays_off",false)
                    check("Aviso de bateria quente","thermal_alert",true)
                    number("Limite de temperatura (°C)","thermal_threshold",42,35,50)
                }
                7 -> AlertDialog.Builder(this).setTitle("Feriados").setItems(arrayOf("Calendário","Configurar região")){_,i->
                    if(i==0)holidayCalendar() else form("Região de feriados"){check("Incluir estado e município de São Paulo","sp_holidays",false);check("Mostrar no dashboard","show_holidays",true)}
                }.setNegativeButton("Fechar",null).show()
                8 -> automationPermissions()
            } }.setNegativeButton("Fechar",null).show()
    }
    private fun layoutSettings() {
        val order = settings.order.toMutableList()
        val right = settings.rightModules.toMutableSet()
        val sizes = settings.sizes.toMutableMap()
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,8,24,8) }
        fun draw() {
            body.removeAllViews()
            body.addView(TextView(this).apply { text = "Defina a coluna, a ordem de cima para baixo e o tamanho de cada módulo. As escolhas ficam salvas."; setPadding(0,0,0,12) })
            order.forEachIndexed { index,module ->
                val block = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                block.addView(TextView(this).apply { text = module.title; textSize = 18f })
                val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val position = Spinner(this).apply {
                    adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,arrayOf("Esquerda","Direita"))
                    setSelection(if(module in right) 1 else 0)
                    onItemSelectedListener = object: AdapterView.OnItemSelectedListener {
                        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
                        override fun onItemSelected(parent: AdapterView<*>?,view: View?,position: Int,id: Long) {
                            if(position == 1) right.add(module) else right.remove(module)
                        }
                    }
                }
                line.addView(position,LinearLayout.LayoutParams(0,-2,1f))
                fun move(delta: Int) {
                    val to = index + delta
                    if(to in order.indices) { order.removeAt(index); order.add(to,module); draw() }
                }
                line.addView(Button(this).apply { text = "↑"; isEnabled = index > 0; contentDescription = "Mover para cima"; setOnClickListener { move(-1) } })
                line.addView(Button(this).apply { text = "↓"; isEnabled = index < order.lastIndex; contentDescription = "Mover para baixo"; setOnClickListener { move(1) } })
                block.addView(line)
                val sizeText = TextView(this).apply { text = "Tamanho: "+(sizes[module] ?: 100)+"%" }
                block.addView(sizeText)
                block.addView(SeekBar(this).apply {
                    max = 50; progress = (sizes[module] ?: 100)-75
                    setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                        override fun onProgressChanged(seekBar: SeekBar?,progress: Int,fromUser: Boolean) {
                            sizes[module] = progress+75; sizeText.text = "Tamanho: "+(progress+75)+"%"
                        }
                    })
                })
                body.addView(block)
            }
        }
        draw()
        val scroll = ScrollView(this).apply { addView(body) }
        AlertDialog.Builder(this).setTitle("Organizar dashboard").setView(scroll)
            .setPositiveButton("Salvar") { _,_ ->
                val edit = prefs.edit().putString("module_order",order.joinToString(","){it.name})
                DockModule.entries.forEach { edit.putBoolean("right_"+it.name,it in right).putInt("size_"+it.name,sizes[it] ?: 100) }
                edit.apply(); applySettings()
            }
            .setNeutralButton("Restaurar padrão") { _,_ ->
                val edit = prefs.edit().remove("module_order")
                DockModule.entries.forEach { edit.remove("right_"+it.name).remove("size_"+it.name) }
                edit.apply(); applySettings()
            }.setNegativeButton("Cancelar",null).show()
    }
    private inner class SettingsForm(val body: LinearLayout) {
        val writers = mutableListOf<(SharedPreferences.Editor) -> Unit>()
        fun check(title: String,key: String,default: Boolean) {
            val field = CheckBox(this@MainActivity).apply { text = title; isChecked = prefs.getBoolean(key,default) }
            body.addView(field); writers.add { it.putBoolean(key,field.isChecked) }
        }
        fun number(title: String,key: String,default: Int,min: Int,max: Int) {
            body.addView(TextView(this@MainActivity).apply { text = title })
            val field = EditText(this@MainActivity).apply { inputType = InputType.TYPE_CLASS_NUMBER; setSingleLine(); setText(prefs.getInt(key,default).toString()) }
            body.addView(field); writers.add { it.putInt(key,field.text.toString().toIntOrNull()?.coerceIn(min,max) ?: default) }
        }
        fun choice(title: String,key: String,options: Array<String>) {
            body.addView(TextView(this@MainActivity).apply { text = title })
            val field = Spinner(this@MainActivity).apply {
                adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,options)
                setSelection(prefs.getInt(key,0).coerceIn(options.indices))
            }
            body.addView(field); writers.add { it.putInt(key,field.selectedItemPosition) }
        }
    }
    private fun form(title: String,build: SettingsForm.() -> Unit) {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,8,32,12) }
        val builder = SettingsForm(body).apply(build)
        val scroll = ScrollView(this).apply { addView(body) }
        AlertDialog.Builder(this).setTitle(title).setView(scroll).setPositiveButton("Salvar") { _,_ ->
            val edit = prefs.edit(); builder.writers.forEach { it(edit) }; edit.apply(); applySettings()
        }.setNegativeButton("Cancelar",null).show()
    }
    private fun diagnostics() {
        val s = controller.state.value
        fun format(status: ServiceStatus): String {
            val stamp = status.updated?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm:ss")) } ?: "Nunca"
            return stamp + if(status.loading) " · atualizando" else if(status.error != null) " · " + status.error else ""
        }
        val network = getSystemService(ConnectivityManager::class.java)
        val capabilities = network?.let { it.getNetworkCapabilities(it.activeNetwork) }
        val connected = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val message = "Abertura automática: "+(if(Build.VERSION.SDK_INT<29 || Settings.canDrawOverlays(this))"autorizada" else "notificação")+"\nAlarmes exatos: "+(if(DockAutomation.exactAllowed(this))"permitidos" else "aproximados")+"\nAdministrador: "+(if(DockAutomation.adminEnabled(this))"ativo" else "inativo")+"\n\nInternet: " + (if(connected) "conectada" else "sem conexão validada") + "\n\nAgenda: " + format(s.calendar) + "\n" + s.calendarSource +
            "\n\nClima: " + format(s.weatherStatus) + "\n" + s.location +
            "\n\nDólar: " + format(s.exchangeStatus) + "\nBateria: " + format(s.batteryStatus) + "\nCâmera: " + format(s.cameraStatus) +
            "\n\nCalendário: " + if(checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED) "permitido" else "sem permissão"
        AlertDialog.Builder(this).setTitle("Diagnóstico dos serviços").setMessage(message)
            .setPositiveButton("Atualizar tudo") { _,_ -> controller.refreshAll() }
            .setNeutralButton("Permissões") { _,_ -> requestNeededPermissions() }
            .setNegativeButton("Fechar",null).show()
    }
    private fun requestNeededPermissions() {
        val missing = listOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.READ_CALENDAR)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if(missing.isNotEmpty()) requestPermissions(missing.toTypedArray(),42)
    }
    override fun onRequestPermissionsResult(requestCode: Int,permissions: Array<out String>,grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode == 42) controller.refreshAll()
    }
    private fun enterImmersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
}
