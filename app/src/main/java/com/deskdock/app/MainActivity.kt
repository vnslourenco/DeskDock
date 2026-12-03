package com.deskdock.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.widget.Toast
import org.json.JSONObject
import java.net.Inet4Address
import java.util.concurrent.atomic.AtomicBoolean
import java.io.File
import com.deskdock.app.data.HealthMonitor
import com.deskdock.app.data.InformationController
import com.deskdock.app.data.InformationRepository
import com.deskdock.app.data.NotesStore
import com.deskdock.app.data.TaskStore
import com.deskdock.app.data.DockTask
import com.deskdock.app.data.LocalPassword
import com.deskdock.app.data.MeetingSkips
import com.deskdock.app.util.WeatherWarnings
import com.deskdock.app.model.CalendarEvent
import com.deskdock.app.data.QuickNote
import com.deskdock.app.util.ProductivityLogic
import com.deskdock.app.util.RadarViewport
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.LocalTime
import com.deskdock.app.data.SettingsBackup
import com.deskdock.app.data.LocalServerService
import com.deskdock.app.data.LocalServerBus
import com.deskdock.app.data.WebSessions
import com.deskdock.app.data.UpdateRepository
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
    private lateinit var root:FrameLayout
    private var mini:CameraSession?=null
    private var miniAddress:String?=null
    private var mosaic:LinearLayout?=null
    private val mosaicPlayers=mutableListOf<CameraSession>()
    private var pendingSnapshot:Bitmap?=null
    private var cameraDialogOpen=false
    private var uiScope: CoroutineScope? = null
    private var forecastJob: Job? = null
    private var rotationJob:Job?=null
    private lateinit var information:InformationController
    private val notesStore by lazy{NotesStore(applicationContext)}
    private val taskStore by lazy{TaskStore(applicationContext)}
    private val localPassword by lazy{LocalPassword(applicationContext)}
    private val skips by lazy{MeetingSkips(applicationContext)}
    private var lastInput=android.os.SystemClock.elapsedRealtime()
    private var saverView:FrameLayout?=null
    private var saverClock:TextView?=null
    private var saverTick=0
    private var dayKey=""
    private var alertOverlay:FrameLayout?=null
    private var alertKey=""
    private var morningOverlay:FrameLayout?=null
    private var briefJob:Job?=null
    private var gestureX=0f;private var gestureY=0f;private var gestureTracking=false
    private var previewConfig:CameraConfig?=null;private var previewCacheAt=0L
    private var previewRetryAt=0L
    private var pageIndex=0
    private val defaultZones=ProductivityLogic.DEFAULT_ZONES
    private val energyStore by lazy{com.deskdock.app.data.EnergyStore.get(applicationContext)}
    private val waterStore by lazy{com.deskdock.app.data.HydrationStore(applicationContext)}
    private var power=com.deskdock.app.data.EnergyStatus()
    private var waterReminderAt=0L
    private var waterWorkSince=0L
    private var lux:Float?=null
    private var brightnessSmoothed:Float?=null
    private val sensors by lazy{getSystemService(android.hardware.SensorManager::class.java)}
    private val lightListener=object:android.hardware.SensorEventListener{
        override fun onAccuracyChanged(s:android.hardware.Sensor?,a:Int){}
        override fun onSensorChanged(e:android.hardware.SensorEvent){val value=e.values.firstOrNull()?.takeIf{it.isFinite()&&it>=0} ?: return;lux=if(lux==null)value else lux!!*.8f+value*.2f;if(uiScope!=null && settings.adaptiveBrightness)brightness(System.currentTimeMillis())}
    }
    private var lastBrightness = -1f
    private var radarDialog:android.app.Dialog?=null
    private val cameraStore by lazy{CameraStore(prefs)}
    private var localDialog:AlertDialog?=null
    private var approvalDialog:AlertDialog?=null
    private val localPending=AtomicBoolean(false)
    private var metrics:HealthMonitor.Metrics?=null
    private val sampler=HealthMonitor.Sampler()
    private var updating=false
    private var pendingUpdate:File?=null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        runCatching{DockSettings.migrateLayout311(prefs)}.onFailure{HealthMonitor.record(this,"Migração de layout",it)}
        settings = effectiveSettings()
        if(intent.getBooleanExtra("scheduled_launch",false) && Build.VERSION.SDK_INT>=27) setTurnScreenOn(true)
        if(HealthMonitor.safeMode(this)) HealthMonitor.setSafe(this,true)
        controller = DashboardController(applicationContext)
        information=InformationController(applicationContext)
        dashboard = DockView(this).apply {
            onLinkRequested={url->openLink(url)}
            onWaterAdd={addWater(it)};onWaterHistory={waterMenu()};onEnergyRequested={energyMenu()}
            onRefreshRequested = { controller.refreshAll(); information.refreshAll() }
            onSettingsRequested = { settingsMenu() }
            onCameraRequested = { openCamera() }
            onDiagnosticsRequested = { diagnostics() }
            onRadarRequested = { showRadar() }
            onTimerRequested = { timerMenu() }
            onHolidaysRequested = { holidayCalendar() }
            onBriefRequested={showBrief()};onWeekRequested={weeklyAgenda()};onTasksRequested={taskMenu()};onSkipRequested={event->confirmSkip(event)};onWorldRequested={worldSettings()};onNotesRequested={notesMenu()};onNetworkRequested={networkHistory()};onRssRequested={rssSettings()};onFootballRequested={footballSettings()};onPageRequested={pageMenu()};onPageSelected={index->pageIndex=index;dashboard.setPage(index);restartRotation(false);syncMini()}
        }
        camera = CameraSession(this) { controller.camera(it) }
        camera.onNotice={Toast.makeText(this,it,Toast.LENGTH_SHORT).show()};camera.onSnapshot={saveSnapshot(it)}
        // 3.12: desenha também na área do entalhe (sem faixa preta) e recua só o necessário para nada ficar sob a câmera.
        if(Build.VERSION.SDK_INT>=28) window.attributes=window.attributes.apply{layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES}
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(5,7,10))
            setOnApplyWindowInsetsListener{v,insets->val cut=if(Build.VERSION.SDK_INT>=28)insets.displayCutout else null;v.setPadding(cut?.safeInsetLeft ?: 0,0,cut?.safeInsetRight ?: 0,0);insets}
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
    private fun effectiveSettings():DockSettings {
        val s=DockSettings.read(prefs).forDate(ZonedDateTime.now())
        return if(HealthMonitor.safeMode(this))s.copy(weather=false,agenda=false,camera=false,fx=false,radar=false,rest=false,sleep=false,wake=false,forceLock=false,animations=false,alternate=false,rotate=false,world=false,notes=false,network=false,wifi=false,rss=false,football=false,tasks=false,week=false,saver=false,hydration=false,adaptiveBrightness=false) else s
    }
    override fun onResume() {
        super.onResume()
        enterImmersive()
        settings = effectiveSettings()
        controller.start()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler{_,e->HealthMonitor.record(this,"Interface",e)})
        uiScope = s
        configureLight();refreshWater()
        s.launch{while(isActive){runCatching{val next=withContext(Dispatchers.IO){energyStore.sample(settings.thermalProtection)};applyEnergy(next);refreshWater();checkWaterReminder()}.onFailure{HealthMonitor.record(this@MainActivity,"Energia e hidratação",it)};delay(15_000L)}}
        lastInput=android.os.SystemClock.elapsedRealtime();dayKey=LocalDate.now().toString();previewCacheAt=0L
        attachLocalServer();ensureLocalServer()
        s.launch{while(isActive){delay(5_000L);runCatching{ensureLocalServer();refreshTasks();notesStore.deliverDue();syncReminder();checkMorningBrief();checkEveningBrief();updateSaver();val today=LocalDate.now().toString();if(today!=dayKey){dayKey=today;applySettings()}}.onFailure{HealthMonitor.record(this@MainActivity,"Rotina",it)}}}
        information.start()
        s.launch{information.state.collect{value->runCatching{footballAlerts(lastFootball,value.football)}.onFailure{HealthMonitor.record(this@MainActivity,"Futebol",it)};lastFootball=value.football;dashboard.updateInformation(value)}}
        refreshProductivity()
        s.launch{while(isActive){runCatching{notesStore.deliverDue();refreshProductivity()}.onFailure{HealthMonitor.record(this@MainActivity,"Lembretes",it)};delay(30_000L)}}
        s.launch { controller.state.collect { state ->
            runCatching{dashboard.render(state,settings);syncMini();syncReminder();checkMorningBrief();checkEveningBrief()}.onFailure{HealthMonitor.record(this@MainActivity,"Renderização",it)}
            runCatching{brightness(state.now)}.onFailure{HealthMonitor.record(this@MainActivity,"Energia",it)}
            runCatching{checkAlerts(state)}.onFailure{HealthMonitor.record(this@MainActivity,"Alertas",it)}
        } }
        s.launch { while(isActive){runCatching{sampler.sample()}.onSuccess{metrics=it};delay(30_000L)} }
        s.launch { while(isActive) { updateTimer(); delay(if(prefs.getLong("timer_end",0)>0) 1000L else 5000L) } }
        DockAutomation.scheduleWake(this)
        val timerEnd=prefs.getLong("timer_end",0); if(timerEnd>System.currentTimeMillis()) DockAutomation.scheduleTimer(this,timerEnd) else DockAutomation.finishTimer(this)
        s.launch { while(isActive) { delay(90_000L); dashboard.shiftForBurnInProtection(settings.shift) } }
        restartForecast();restartRotation()
        s.launch{delay(20_000L);checkUpdate(quiet=true)}
    }
    override fun onPause() {
        sensors?.unregisterListener(lightListener);lux=null;brightnessSmoothed=null
        detachLocalServer();closeSheet()
        dismissBrief();dismissReminder();hideSaver(); radarDialog?.dismiss(); radarDialog=null
        uiScope?.cancel(); uiScope = null;
        stopMini();closeMosaic();camera.stopSession(); forecastJob = null;rotationJob=null
        information.stop()
        controller.stop()
        super.onPause()
    }
    override fun onDestroy() {
        closeLocalConfig();stopMini();closeMosaic();camera.dispose();pendingSnapshot?.recycle();pendingSnapshot=null;super.onDestroy()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if(hasFocus) enterImmersive();if(::dashboard.isInitialized && ::camera.isInitialized)syncMini() }
    @Deprecated("Legacy back handling for Android 8 compatibility")
    override fun onBackPressed() { if(sheet!=null)closeSheet() else if(alertOverlay!=null){notesStore.pending().firstOrNull()?.let{notesStore.acknowledge(it.id)};dismissReminder();syncReminder();syncMini()} else if(morningOverlay!=null){dismissBrief();syncMini()} else if(camera.isOpen()) camera.stopSession() else if(mosaic!=null)closeMosaic() else super.onBackPressed() }
    private fun brightness(now: Long) {
        val time=Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
        val working=settings.working(time)
        val sleeping=settings.sleep && !working
        if(sleeping) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if(camera.isOpen()) camera.stopSession()
            closeMosaic();stopMini()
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
        val scheduled=(if(working)settings.dayBrightness else settings.nightBrightness)/100f
        val target=if(settings.adaptiveBrightness && lux!=null)com.deskdock.app.util.EnergyLogic.brightness(lux!!,settings.brightnessMin,maxOf(settings.brightnessMin,settings.brightnessMax)).coerceAtMost(scheduled) else scheduled
        val smooth=if(settings.adaptiveBrightness && lux!=null) (brightnessSmoothed?.let{it*.75f+target*.25f} ?: target) else target
        brightnessSmoothed=smooth
        val value=if(saverView!=null) .08f else if(sleeping) -1f else minOf(smooth,com.deskdock.app.util.EnergyLogic.cap(power.stage))
        if (kotlin.math.abs(value-lastBrightness)>=.01f || (value<0)!=(lastBrightness<0)) { lastBrightness = value; window.attributes = window.attributes.apply { screenBrightness = value } }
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
        settings = effectiveSettings()
        if(!settings.thermalProtection){com.deskdock.app.data.ThermalGate.stage=0;power=power.copy(stage=0);dashboard.updateEnergy(power)}
        configureLight();refreshWater()
        dashboard.render(controller.state.value,settings,true);syncMini()
        if(!settings.shift) dashboard.shiftForBurnInProtection(false)
        brightness(System.currentTimeMillis()); restartForecast();restartRotation(); DockAutomation.scheduleWake(this)
        refreshProductivity();refreshTasks();hideSaver();information.configChanged();controller.refreshAll();ensureLocalServer()
    }
    private fun loadCameras():List<CameraConfig>?=try{cameraStore.load()}catch(e:Exception){HealthMonitor.record(this,"Cofre de câmeras",e);Toast.makeText(this,"Não foi possível acessar as câmeras. Dados preservados.",Toast.LENGTH_LONG).show();null}
    private fun saveCameras(list:List<CameraConfig>):Boolean=try{cameraStore.save(list);previewCacheAt=0L;true}catch(e:Exception){HealthMonitor.record(this,"Cofre de câmeras",e);Toast.makeText(this,"Não foi possível salvar as câmeras",Toast.LENGTH_LONG).show();false}
    private fun stopMini(){
        val old=mini;mini=null;miniAddress=null;previewRetryAt=0L
        old?.dispose();dashboard.cameraPreviewHost.removeAllViews()
    }
    private fun syncMini(){
        val host=dashboard.cameraPreviewHost
        if(uiScope==null || sheet!=null || power.stage>=1 || saverView!=null || alertOverlay!=null || morningOverlay!=null || !settings.camera || !settings.cameraMini || host.visibility!=View.VISIBLE || camera.isOpen() || mosaic!=null || cameraDialogOpen || radarDialog!=null || !hasWindowFocus()){
            if(mini!=null)stopMini();return
        }
        val now=android.os.SystemClock.elapsedRealtime()
        if(previewCacheAt==0L || now-previewCacheAt>30_000L){previewConfig=runCatching{cameraStore.load().firstOrNull()}.getOrNull();previewCacheAt=now}
        val config=previewConfig
        if(config==null){
            if(host.childCount==0)host.addView(TextView(this).apply{text="Cadastrar câmera";gravity=Gravity.CENTER;setTextColor(Color.WHITE);setOnClickListener{editCamera(null)}},FrameLayout.LayoutParams(-1,-1))
            return
        }
        val address=config.url
        if(mini!=null && miniAddress==address && (previewRetryAt==0L || now<previewRetryAt))return
        if(host.width<=0 || host.height<=0){host.post{if(host.width>0 && host.height>0)syncMini()};return}
        stopMini()
        previewRetryAt=0L
        val player=CameraSession(this,true){error -> if(error==null)previewRetryAt=0L else previewRetryAt=android.os.SystemClock.elapsedRealtime()+120_000L }
        mini=player;miniAddress=address
        player.onExpand={openFull(config)}
        host.addView(player,FrameLayout.LayoutParams(-1,-1))
        host.addView(TextView(this).apply{text=config.name+" · ampliar";setTextColor(Color.WHITE);setBackgroundColor(Color.argb(180,15,20,30));setPadding(8,6,8,6);setOnClickListener{openFull(config)}},FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        player.post{if(mini===player && host.visibility==View.VISIBLE)player.open(address,settings.cameraSeconds,test=true)}
    }
    private fun openFull(config:CameraConfig){
        if(!videoAllowed())return
        closeMosaic();stopMini()
        camera.open(config.url,settings.cameraSeconds,onClosed={if(uiScope!=null)dashboard.post{syncMini()}})
    }
    private fun closeMosaic(){
        val old=mosaic ?: return
        mosaic=null;mosaicPlayers.forEach{it.dispose()};mosaicPlayers.clear();root.removeView(old)
    }
    private fun showMosaic(configs:List<CameraConfig>){
        if(!videoAllowed())return
        if(configs.size<2)return
        camera.stopSession();stopMini();closeMosaic()
        val view=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.BLACK);elevation=25f}
        val bar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        bar.addView(TextView(this).apply{text="Mosaico · dois streams";setTextColor(Color.WHITE);setPadding(12,8,8,8)},LinearLayout.LayoutParams(0,-2,1f))
        bar.addView(Button(this).apply{text="Fechar";setOnClickListener{closeMosaic();syncMini()}})
        val cells=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        view.addView(bar);view.addView(cells,LinearLayout.LayoutParams(-1,0,1f))
        mosaic=view;root.addView(view,FrameLayout.LayoutParams(-1,-1))
        configs.take(2).forEach{config->
            val cell=FrameLayout(this)
            val player=CameraSession(this,true){_ -> };mosaicPlayers.add(player)
            player.onExpand={openFull(config)}
            cell.addView(player,FrameLayout.LayoutParams(-1,-1))
            cell.addView(TextView(this).apply{text=config.name;setTextColor(Color.WHITE);setBackgroundColor(Color.argb(180,16,22,30));setPadding(10,8,10,8);setOnClickListener{openFull(config)}},FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
            cells.addView(cell,LinearLayout.LayoutParams(0,-1,1f))
            player.open(config.url,settings.cameraSeconds,test=true)
        }
    }
    private fun openCamera() {
        if(!videoAllowed())return
        val cameras=loadCameras() ?: return
        if(cameras.isEmpty()){editCamera(null);return}
        if(cameras.size==1){openFull(cameras[0]);return}
        val entries=cameras.map{it.name}+if(cameras.size>=2)listOf("Mosaico (selecionar duas câmeras)") else emptyList()
        AlertDialog.Builder(this).setTitle("Câmeras").setItems(entries.toTypedArray()){_,i->
            if(i<cameras.size)openFull(cameras[i])
            else AlertDialog.Builder(this).setTitle("Primeira câmera").setItems(cameras.map{it.name}.toTypedArray()){_,first->
                val rest=cameras.filterIndexed{index,_->index!=first}
                AlertDialog.Builder(this).setTitle("Segunda câmera").setItems(rest.map{it.name}.toTypedArray()){_,second->showMosaic(listOf(cameras[first],rest[second]))}.setNegativeButton("Cancelar",null).show()
            }.setNegativeButton("Cancelar",null).show()
        }.setNegativeButton("Fechar",null).show()
    }
    private fun cameraConfig() {
        val cameras=loadCameras() ?: return
        AlertDialog.Builder(this).setTitle("Gerenciar câmeras")
            .setItems((cameras.map{it.name}+"Adicionar câmera").toTypedArray()){_,index->editCamera(index.takeIf{it<cameras.size})}
            .setNegativeButton("Fechar",null).show()
    }
    private fun editCamera(index:Int?) {
        val list=loadCameras()?.toMutableList() ?: return
        val old=index?.let{list.getOrNull(it)}
        val name=EditText(this).apply{hint="Nome (ex.: Rua)";setSingleLine();setText(old?.name.orEmpty())}
        val url=EditText(this).apply{hint="rtsp://…"; inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI;setText(old?.url.orEmpty())}
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8);addView(name);addView(url)}
        val testButton=Button(this).apply{text="Testar vídeo (LibVLC)"}
        body.addView(testButton)
        val builder=AlertDialog.Builder(this).setTitle(if(old==null)"Adicionar câmera" else "Editar câmera")
            .setMessage("O endereço e as credenciais ficam neste aparelho.").setView(body)
            .setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null)
        if(old!=null) builder.setNeutralButton("Excluir"){_,_->
            AlertDialog.Builder(this).setTitle("Excluir "+old.name+"?").setPositiveButton("Excluir"){_,_->camera.stopSession();stopMini();list.removeAt(index!!);saveCameras(list);dashboard.post{syncMini()}}.setNegativeButton("Cancelar",null).show()
        }
        val dialog=builder.create()
        cameraDialogOpen=true;stopMini()
        dialog.setOnDismissListener{cameraDialogOpen=false;dashboard.post{syncMini()}}
        testButton.setOnClickListener{
            val u=url.text.toString().trim()
            if(!CameraStore.valid(u)){url.error="Informe uma URL RTSP válida";return@setOnClickListener}
            dialog.hide()
            camera.open(u,settings.cameraSeconds,test=true,onClosed={if(!isFinishing && !isDestroyed && uiScope!=null)dialog.show() else dialog.dismiss()})
        }
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val n=name.text.toString().trim();val u=url.text.toString().trim()
            if(n.isBlank())name.error="Informe um nome"
            else if(!CameraStore.valid(u))url.error="Informe uma URL RTSP válida"
            else {
                val config=CameraConfig(n,u)
                if(index==null)list.add(config) else list[index]=config
                camera.stopSession();stopMini();if(saveCameras(list))dialog.dismiss()
            }
        }}
        dialog.show()
    }
    private fun saveSnapshot(bitmap:Bitmap){
        pendingSnapshot?.recycle();pendingSnapshot=bitmap
        try{startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("image/jpeg").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"DeskDock-"+System.currentTimeMillis()+".jpg"),64)}
        catch(e:Exception){pendingSnapshot?.recycle();pendingSnapshot=null;Toast.makeText(this,"Não foi possível abrir o seletor de arquivos",Toast.LENGTH_SHORT).show()}
    }
    private fun updateTimer() {
        val end=prefs.getLong("timer_end",0); val paused=prefs.getLong("timer_paused",0)
        if(end>0 && end<=System.currentTimeMillis()) DockAutomation.finishTimer(this)
        val remaining=ExtraLogic.secondsLeft(prefs.getLong("timer_end",0),System.currentTimeMillis())
        val value=when{
            remaining>0 -> ExtraLogic.timerLabel(remaining)
            paused>0 -> ExtraLogic.timerLabel(paused)+" · pausado"
            prefs.getBoolean("timer_finished",false) -> "Tempo encerrado"
            else -> "Pronto"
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
        if(!videoAllowed())return
        val scope=uiScope ?: return
        radarDialog?.dismiss()
        stopMini()
        val dialog=android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen)
        // 3.15: tela do radar no visual do painel (barra compacta, seletores segmentados, indicador de quadros).
        fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
        val fg=Color.rgb(236,239,244);val mutedColor=Color.rgb(154,166,180);val strokeColor=Color.rgb(28,36,48);val panelColor=Color.rgb(14,19,26);val accentColor=Color.rgb(141,180,232)
        fun shape(fill:Int,r:Int,line:Int?=null)=android.graphics.drawable.GradientDrawable().apply{setColor(fill);cornerRadius=dp(r).toFloat();if(line!=null)setStroke(dp(1),line)}
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(5,7,10))}
        val toolbar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(14),dp(8),dp(10),dp(8))}
        val titleBox=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        titleBox.addView(TextView(this).apply{text="Radar de chuva";textSize=15f;setTextColor(fg);typeface=android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL)})
        val caption=TextView(this).apply{setTextColor(Color.WHITE);textSize=11.5f;text="Carregando…";maxLines=2;setPadding(0,dp(2),0,0)}
        titleBox.addView(caption)
        toolbar.addView(titleBox,LinearLayout.LayoutParams(0,-2,1f))
        val image=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;setBackgroundColor(Color.BLACK);contentDescription="Mapa de chuva de Pirituba ou Grande São Paulo"}
        val bottom=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(dp(14),dp(6),dp(14),dp(7))}
        val dots=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
        val credit=TextView(this).apply{setTextColor(mutedColor);textSize=10f;text="RainViewer · © OpenStreetMap contributors";gravity=Gravity.END;setOnClickListener{runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.rainviewer.com/")))}}}
        bottom.addView(dots,LinearLayout.LayoutParams(-2,-2))
        bottom.addView(credit,LinearLayout.LayoutParams(0,-2,1f))
        body.addView(toolbar,LinearLayout.LayoutParams(-1,-2))
        body.addView(image,LinearLayout.LayoutParams(-1,0,1f))
        body.addView(bottom,LinearLayout.LayoutParams(-1,-2))
        dialog.setContentView(body)
        var job:Job?=null;var animation:Job?=null;var frames:List<RadarRepository.Frame> = emptyList();var zoom=RadarViewport.LOCAL;var generation=0;var animated=false;var cursor=0;var displayedZoom=zoom;var loadedAnimation=false;var failed=false
        fun showFrame(){
            val frame=frames.getOrNull(cursor) ?: return
            image.setImageBitmap(frame.bitmap)
            val stamp=Instant.ofEpochMilli(frame.time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))
            val age=com.deskdock.app.util.RadarFreshness.ageMinutes(frame.time,System.currentTimeMillis())
            val now=System.currentTimeMillis()
            val future=loadedAnimation
            val stale=if(future)frame.time<=now else age>=com.deskdock.app.util.RadarFreshness.STALE_MINUTES
            val offset=((frame.time-now+59_999L)/60_000L).coerceAtLeast(0L)
            caption.setTextColor(if(stale || failed)Color.rgb(244,195,118) else Color.WHITE)
            caption.text=(if(displayedZoom==RadarViewport.LOCAL)"Pirituba" else "Grande SP")+" · "+stamp+
                (if(future) " · "+(if(stale)"previsão expirada" else "+$offset min")+" · "+(cursor+1)+"/"+frames.size else " · há "+age+" min · observado")+
                (if(stale && !future)" · fonte atrasada" else "")+(if(failed)" · falha na consulta" else "")
            credit.text=if(future)"Previsão experimental: LibreWXR · NOAA RRQPE / ECMWF / WRF-SMN · © OpenStreetMap" else "RainViewer · © OpenStreetMap contributors"
            credit.setOnClickListener{runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(if(future)"https://librewxr.net/" else "https://www.rainviewer.com/")))}}
            dots.removeAllViews()
            if(frames.size>1)frames.indices.forEach{i->dots.addView(View(this).apply{background=shape(if(i==cursor)accentColor else Color.rgb(42,52,66),3)},LinearLayout.LayoutParams(dp(if(i==cursor)16 else 7),dp(6)).apply{marginEnd=dp(4)})}
        }
        fun play(){
            animation?.cancel();animation=null
            if(animated && loadedAnimation && frames.size>1)animation=scope.launch{while(isActive){val valid=frames.indices.filter{frames[it].time>System.currentTimeMillis()};if(valid.isEmpty()){caption.text="Previsão expirada · toque em Atualizar";caption.setTextColor(Color.rgb(244,195,118));break};if(cursor !in valid)cursor=valid.first();showFrame();delay(if(cursor==valid.last())1200L else 850L);cursor=valid[(valid.indexOf(cursor)+1)%valid.size]}}
        }
        fun fetch(){
            if(image.width<=0 || image.height<=0)return
            val request=++generation;val requestedZoom=zoom;val aspect=image.width.toDouble()/image.height
            job?.cancel();animation?.cancel();failed=false
            if(displayedZoom!=requestedZoom || loadedAnimation!=animated){image.setImageDrawable(null);frames.forEach{it.bitmap.recycle()};frames=emptyList();loadedAnimation=false}
            caption.setTextColor(Color.WHITE);caption.text=if(animated)"Buscando previsão dos próximos 60 min…" else "Radar · buscando imagem mais recente…"
            val wantsAnimation=animated
            job=scope.launch{
                var fresh:List<RadarRepository.Frame> = emptyList()
                try{
                    val loaded=withContext(Dispatchers.IO){val value=RadarRepository(applicationContext).frames(requestedZoom,aspect,wantsAnimation);fresh=value;value}
                    if(!dialog.isShowing || request!=generation)return@launch
                    image.setImageDrawable(null);frames.forEach{it.bitmap.recycle()};frames=loaded;fresh=emptyList()
                    displayedZoom=requestedZoom;loadedAnimation=wantsAnimation;cursor=if(wantsAnimation)0 else frames.lastIndex;showFrame();play()
                }catch(e:CancellationException){throw e}catch(e:Exception){if(request==generation){HealthMonitor.record(this@MainActivity,"Radar",e);failed=true;caption.setTextColor(Color.rgb(244,195,118));if(frames.isEmpty()){caption.text=if(wantsAnimation)"Previsão futura indisponível · tente Atualizar ou Radar atual" else "Radar indisponível · tente Atualizar";credit.text=if(wantsAnimation)"LibreWXR · previsão experimental" else "RainViewer · © OpenStreetMap contributors"} else {cursor=if(wantsAnimation)0 else frames.lastIndex;showFrame()}}}
                finally{fresh.forEach{it.bitmap.recycle()}}
            }
        }
        fun pill(text:String,action:()->Unit)=TextView(this).apply{
            this.text=text;textSize=12f;gravity=Gravity.CENTER;setPadding(dp(11),dp(7),dp(11),dp(7));isClickable=true;isFocusable=true;setOnClickListener{action()}
        }
        fun segmented(vararg items:Pair<String,()->Unit>):List<TextView>{
            val box=LinearLayout(this).apply{background=shape(panelColor,9,strokeColor);setPadding(dp(3),dp(3),dp(3),dp(3))}
            val views=items.map{(t,a)->pill(t,a).also{box.addView(it)}}
            toolbar.addView(box,LinearLayout.LayoutParams(-2,-2).apply{marginStart=dp(8)})
            return views
        }
        fun mark(views:List<TextView>,index:Int)=views.forEachIndexed{i,v->v.background=if(i==index)shape(Color.rgb(30,42,58),6) else null;v.setTextColor(if(i==index)fg else mutedColor)}
        lateinit var area:List<TextView>;lateinit var mode:List<TextView>
        area=segmented("Pirituba" to {zoom=RadarViewport.LOCAL;mark(area,0);fetch()},"Grande SP" to {zoom=RadarViewport.REGION;mark(area,1);fetch()})
        mode=segmented("Radar atual" to {animated=false;mark(mode,0);fetch()},"Previsão +1h" to {animated=true;mark(mode,1);fetch()})
        mark(area,0);mark(mode,0)
        fun iconButton(res:Int,description:String,action:()->Unit)=toolbar.addView(FrameLayout(this).apply{
            background=shape(panelColor,9,strokeColor);contentDescription=description;isClickable=true;isFocusable=true;setOnClickListener{action()}
            addView(ImageView(this@MainActivity).apply{setImageResource(res);imageTintList=android.content.res.ColorStateList.valueOf(Color.rgb(201,210,221))},FrameLayout.LayoutParams(dp(17),dp(17),Gravity.CENTER))
        },LinearLayout.LayoutParams(dp(40),dp(36)).apply{marginStart=dp(8)})
        iconButton(R.drawable.ic_dd_refresh,"Atualizar radar"){fetch()}
        iconButton(R.drawable.ic_dd_close,"Fechar radar"){dialog.dismiss()}
        dialog.setOnDismissListener{generation++;job?.cancel();animation?.cancel();image.setImageDrawable(null);frames.forEach{it.bitmap.recycle()};frames=emptyList();if(radarDialog===dialog)radarDialog=null;dashboard.post{syncMini()}}
        radarDialog=dialog
        dialog.show()
        dialog.window?.apply{
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
            setLayout(-1,-1)
            decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        image.addOnLayoutChangeListener{_,l,t,r,b,ol,ot,or,ob->if(r-l>0 && b-t>0 && job==null && frames.isEmpty())fetch()}
        image.post{if(job==null && dialog.isShowing)fetch()}
    }
    private fun checkAlerts(s:DashboardState) {
        rainSoonAlert(s)
        val temp=s.battery.temperatureC
        if(settings.thermalAlert && temp!=null && temp>=settings.thermalThreshold) {
            if(!prefs.getBoolean("thermal_notified",false)) {
                prefs.edit().putBoolean("thermal_notified",true).apply()
                DockAutomation.notify(this,53,"Bateria quente","Temperatura: "+temp+" °C. Verifique a ventilação e o carregamento.")
            }
        } else if((temp!=null && temp<settings.thermalThreshold-2) || !settings.thermalAlert) prefs.edit().remove("thermal_notified").apply()
        val w=s.weather
        if(settings.rainAlert && w!=null && s.weatherStatus.error==null && s.now-w.updatedAtMillis<45*60_000L) {
            WeatherWarnings.upcoming(w.hourly,s.now).forEach{warning->val key="warning_"+warning.kind;if(prefs.getLong(key,0)!=warning.at){prefs.edit().putLong(key,warning.at).apply();DockAutomation.notify(this,100+warning.kind.hashCode().and(0x7fff),"Previsão · "+warning.kind,"Possibilidade às "+warning.hour+" · Open-Meteo (não é alerta oficial).")}}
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
        val categories = arrayOf("Módulos do painel","Aparência e horário","Agenda e clima","Câmeras RTSP","Diagnóstico e permissões","Organizar painéis (prévia)","Automação e energia","Feriados","Permissões de automação","Configurar pelo computador","Backup e atualização","Estabilidade e recuperação","Dashboards e produtividade","Informações e rede","Hidratação","Energia e bateria")
        fun open(which:Int) { when(which) {
                0 -> form(categories[0]) { check("Clima","module_weather",true); check("Agenda","module_agenda",true); check("Bateria","module_battery",true); check("Câmera","module_camera",true); check("Dólar","module_fx",true); check("Temporizador","module_timer",true); check("Radar de chuva","module_radar",true); check("Feriados","show_holidays",true);check("Relógios internacionais","module_world",true);check("Anotações","module_notes",true);check("Expediente","module_work",true);check("Internet","module_network",true);check("Wi-Fi","module_wifi",true);check("Notícias RSS","module_rss",ProductivityLogic.DEFAULT_INFO);check("Futebol","module_football",ProductivityLogic.DEFAULT_INFO);check("Tarefas","module_tasks",true);check("Agenda semanal","module_week",true);check("Hidratação","module_hydration",true) }
                1 -> form(categories[1]) {
                    check("Modo noturno automático","night_mode",true)
                    check("Descanso fora do expediente","rest_mode",false)
                    check("Deslocamento contra retenção","pixel_shift",true)
                    check("Expediente de segunda a sexta","weekends_off",ProductivityLogic.DEFAULT_WEEKENDS_OFF)
                    number("Início do expediente (0–23)","work_start",ProductivityLogic.DEFAULT_START,0,23)
                    number("Fim do expediente (0–23)","work_end",ProductivityLogic.DEFAULT_END,0,23)
                    number("Brilho de dia (%)","day_brightness",65,5,100)
                    number("Brilho fora do expediente (%)","night_brightness",15,1,100)
                    choice("Cor de destaque","accent",arrayOf("Azul aço","Azul vivo","Âmbar","Lavanda","Coral","Monocromático"))
                    choice("Tema dos painéis","surface_theme",arrayOf("Grafite azulado","Neutro","Meia-noite"))
                    check("Animações suaves","animations",true)
                }
                2 -> form(categories[2]) {
                    check("Contagem regressiva","show_countdown",true)
                    check("Dashboard adaptativo (reuniões)","adaptive_layout",true)
                    check("Barra de progresso da reunião","meeting_progress",true)
                    check("Mostrar agenda de amanhã","agenda_tomorrow",true)
                    check("Aviso de previsão de chuva forte","rain_alert",true)
                    check("Aviso de chuva na próxima hora (radar, experimental)","nowcast_alert",true)
                    check("Qualidade do ar","show_air",true)
                    check("Índice UV","show_uv",true)
                    check("Nascer e pôr do sol","show_sun",true)
                    check("Alternar previsões automaticamente","forecast_alternate",false)
                    number("Previsão horária (segundos)","hourly_seconds",60,10,300)
                    number("Previsão diária (segundos)","daily_seconds",30,10,300)
                }
                3 -> AlertDialog.Builder(this).setTitle("Câmera RTSP").setItems(arrayOf("Gerenciar câmeras","Tempo de exibição","Miniatura no painel")) { _, item ->
                    when(item){0->cameraConfig();1->form("Tempo de exibição"){number("Retorno ao painel (segundos)","camera_seconds",30,10,300)};2->form("Miniatura"){check("Exibir primeira câmera no painel principal","camera_mini",false)}}
                }.setNegativeButton("Fechar",null).show()
                4 -> diagnostics()
                5 -> layoutSettings()
                6 -> form(categories[6]) {
                    check("Iniciar após reiniciar (requer permissão no Android 10+)","start_on_boot",false)
                    check("Permitir que a tela apague fora do expediente","sleep_screen",false)
                    check("Bloquear imediatamente (requer administrador; exige desbloqueio)","force_lock",false)
                    check("Acordar tela no início do expediente","wake_screen",false)
                    check("Não trabalhar aos sábados e domingos","weekends_off",ProductivityLogic.DEFAULT_WEEKENDS_OFF)
                    check("Respeitar feriados no expediente","holidays_off",false)
                    check("Aviso de bateria quente","thermal_alert",true)
                    number("Limite de temperatura (°C)","thermal_threshold",42,35,50)
                }
                7 -> AlertDialog.Builder(this).setTitle("Feriados").setItems(arrayOf("Calendário","Configurar região")){_,i->
                    if(i==0)holidayCalendar() else form("Região de feriados"){check("Incluir estado e município de São Paulo","sp_holidays",false);check("Mostrar no dashboard","show_holidays",true)}
                }.setNegativeButton("Fechar",null).show()
                8 -> automationPermissions()
                9 -> openLocalConfig()
                10 -> maintenanceMenu()
                11 -> healthMenu()
                12 -> productivityMenu()
                13 -> infoMenu()
                14 -> waterMenu()
                15 -> energyMenu()
            } }
        val details=arrayOf("Ligue e desligue clima, agenda, câmera, dólar e outros","Tema, cor de destaque, brilho e expediente","Reuniões, contagem regressiva, chuva, UV e ar","Cadastrar câmeras, tempo de exibição e miniatura","Estado das fontes de dados e permissões","Ordem, coluna e tamanho de cada módulo","Iniciar no boot, apagar e acordar a tela","Calendário e feriados de São Paulo","Notificações, alarmes exatos e abertura automática","Endereço, senha e acesso pelo navegador","Backup completo e atualização do app","Modo seguro e histórico de falhas","Rotação, relógios, lembretes, tarefas e gestos","Internet, Wi-Fi, fontes RSS e Corinthians","Meta diária e lembretes de água","Bateria, temperatura e brilho adaptativo")
        val version=runCatching{packageManager.getPackageInfo(packageName,0).versionName}.getOrNull().orEmpty()
        menuSheet("Ajustes","DeskDock "+version+" · toque em uma categoria",categories.mapIndexed{i,t->Tile(t,details.getOrElse(i){""}){open(i)}})
    }
    private fun availablePages():List<Int>{
        val active=buildSet{add(DockModule.CLOCK);if(settings.world)add(DockModule.WORLD);if(settings.notes)add(DockModule.NOTES);if(settings.timer)add(DockModule.TIMER);if(settings.workProgress)add(DockModule.WORK);if(settings.tasks)add(DockModule.TASKS);if(settings.week)add(DockModule.WEEK);if(settings.hydration)add(DockModule.HYDRATION);if(settings.network || settings.wifi)add(DockModule.NETWORK);if(settings.rss)add(DockModule.RSS);if(settings.football)add(DockModule.FOOTBALL)}
        return ProductivityLogic.pages(active,settings.hiddenPages)
    }
    private fun pageMenu(){
        val pages=availablePages()
        AlertDialog.Builder(this).setTitle("Selecionar dashboard").setItems(pages.map{ProductivityLogic.names[it]}.toTypedArray()){_,index->pageIndex=pages[index];dashboard.setPage(pageIndex);restartRotation(false)}.setNegativeButton("Fechar",null).show()
    }
    private fun restartRotation(reset:Boolean=true){
        rotationJob?.cancel()
        val pages=availablePages()
        if(reset && pageIndex !in pages)pageIndex=0
        dashboard.setPage(pageIndex)
        if(!settings.rotate || pages.size<2)return
        rotationJob=uiScope?.launch{
            while(isActive){
                delay((settings.pageSeconds.getOrNull(pageIndex) ?: settings.rotateSeconds)*1000L)
                if(!hasWindowFocus() || sheet!=null || camera.isOpen() || mosaic!=null || radarDialog?.isShowing==true || saverView!=null || alertOverlay!=null || morningOverlay!=null)continue
                val state=controller.state.value
                val now=System.currentTimeMillis()
                val fresh=state.agendaDate==LocalDate.now().toString() && state.calendar.updated!=null && state.calendar.error==null
                if(settings.agenda && ProductivityLogic.meetingPriority(state.events,now,fresh)){pageIndex=0;dashboard.setPage(0);continue}
                val available=availablePages()
                pageIndex=available[(available.indexOf(pageIndex)+1).coerceAtLeast(0)%available.size]
                dashboard.setPage(pageIndex);syncMini()
            }
        }
    }
    private fun refreshProductivity(){
        val zones=runCatching{ProductivityLogic.validZones(prefs.getString("world_zones",defaultZones).orEmpty())}.getOrDefault(emptyList())
        dashboard.updateProductivity(notesStore.load(),zones)
    }
    private fun productivityMenu(){
        AlertDialog.Builder(this).setTitle("Dashboards e produtividade").setItems(arrayOf("Rotação automática","Relógios internacionais","Anotações e lembretes","Indicador de expediente","Habilitar painéis","Agenda semanal / ignoradas","Quadro de tarefas","Modo fim de semana","Protetor de tela","Resumo matinal","Gestos")){_,i->when(i){
            0 -> form("Rotação automática"){check("Alternar dashboards automaticamente","rotate_pages",false);(0..3).forEach{i->number(ProductivityLogic.names[i]+" (segundos)","rotate_page_"+i,prefs.getInt("rotate_seconds",30),10,300)}}
            1 -> worldSettings()
            2 -> notesMenu()
            5 -> weeklyAgenda()
            6 -> taskMenu()
            7 -> form("Modo fim de semana"){check("Ativar no sábado e domingo","weekend_mode",false);DockModule.entries.filter{it!=DockModule.CLOCK}.forEach{check(it.title,"weekend_"+it.name,it in DockSettings().weekendModules)}}
            9 -> AlertDialog.Builder(this).setTitle("Resumo matinal").setItems(arrayOf("Consultar agora","Configurar")){_,i->if(i==0)showMorningBrief()else form("Resumos"){check("Resumo no início do expediente","morning_brief",true);check("Resumo no fim do expediente","evening_brief",true);number("Duração (segundos)","brief_seconds",90,15,300)}}.setNegativeButton("Fechar",null).show()
            10 -> form("Gestos"){check("Deslizar horizontalmente entre painéis","swipe_pages",true)}
            8 -> form("Protetor de tela"){check("Ativar relógio em repouso","screen_saver",false);number("Inatividade (minutos)","saver_minutes",5,1,120)}
            4 -> form("Painéis visíveis"){check("Produtividade","panel_1",true);check("Rede","panel_2",true);check("Notícias e futebol","panel_3",true)}
            3 -> form("Indicador de expediente"){check("Mostrar progresso","module_work",true);number("Início (hora)","work_start",ProductivityLogic.DEFAULT_START,0,23);number("Fim (hora)","work_end",ProductivityLogic.DEFAULT_END,0,23)}
        }}.setNegativeButton("Fechar",null).show()
    }
    private fun worldSettings(){
        val selected=runCatching{ProductivityLogic.validZones(prefs.getString("world_zones",defaultZones).orEmpty())}.getOrDefault(emptyList()).toMutableList()
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,12,24,12)}
        val list=TextView(this).apply{textSize=16f;setPadding(0,0,0,12)}
        fun render(){list.text=if(selected.isEmpty())"Nenhuma cidade" else selected.joinToString("\n")}
        render();body.addView(list)
        val search=Button(this).apply{text="Adicionar cidade / fuso";setOnClickListener{
            if(selected.size>=8){Toast.makeText(this@MainActivity,"Máximo de 8 cidades",Toast.LENGTH_SHORT).show();return@setOnClickListener}
            val all=ZoneId.getAvailableZoneIds().filter{it.contains("/") && !it.startsWith("Etc/")}.sorted()
            val query=EditText(this@MainActivity).apply{hint="Buscar cidade, ex.: Dubai"}
            val lv=ListView(this@MainActivity)
            val adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_list_item_1,all.toMutableList());lv.adapter=adapter
            query.addTextChangedListener(object:android.text.TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){adapter.clear();adapter.addAll(all.filter{it.replace('_',' ').contains(s?.toString().orEmpty(),true)});adapter.notifyDataSetChanged()}
                override fun afterTextChanged(s:android.text.Editable?){}
            })
            val view=LinearLayout(this@MainActivity).apply{orientation=LinearLayout.VERTICAL;addView(query);addView(lv,LinearLayout.LayoutParams(-1,0,1f))}
            val dialog=AlertDialog.Builder(this@MainActivity).setTitle("Selecionar fuso").setView(view).setNegativeButton("Cancelar",null).create()
            lv.setOnItemClickListener{_,_,position,_->adapter.getItem(position)?.let{if(it !in selected)selected.add(it)};render();dialog.dismiss()}
            dialog.show();dialog.window?.setLayout(-1,-1)
        }}
        body.addView(search)
        body.addView(Button(this).apply{text="Remover cidade";setOnClickListener{
            AlertDialog.Builder(this@MainActivity).setTitle("Remover").setItems(selected.toTypedArray()){_,i->selected.removeAt(i);render()}.setNegativeButton("Cancelar",null).show()
        }})
        AlertDialog.Builder(this).setTitle("Relógios internacionais").setView(ScrollView(this).apply{addView(body)}).setPositiveButton("Salvar"){_,_->prefs.edit().putString("world_zones",selected.joinToString("\n")).apply();refreshProductivity()}.setNegativeButton("Cancelar",null).show()
    }
    private fun notesMenu(){
        val notes=notesStore.load()
        val entries=listOf("Adicionar anotação / lembrete")+notes.map{n->n.text.take(75)+(if(n.due>0)" · "+Instant.ofEpochMilli(n.due).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm")) else "")}
        AlertDialog.Builder(this).setTitle("Anotações e lembretes").setItems(entries.toTypedArray()){_,i->
            if(i==0)editNote(null) else editNote(notes[i-1])
        }.setNegativeButton("Fechar",null).show()
    }
    private fun editNote(old:QuickNote?){
        val text=EditText(this).apply{hint="Informação / alerta";setText(old?.text.orEmpty());maxLines=5;filters=arrayOf(android.text.InputFilter.LengthFilter(500))}
        var due=old?.due ?: 0L
        val dueLabel=TextView(this)
        fun refreshDue(){dueLabel.text=if(due==0L)"Sem horário" else "Próximo horário: "+Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))}
        refreshDue()
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8);addView(text);addView(dueLabel)}
        body.addView(Button(this).apply{this.text="Definir data e hora";setOnClickListener{
            val zone=ZoneId.systemDefault();val initial=if(due>0)Instant.ofEpochMilli(due).atZone(zone) else ZonedDateTime.now().plusHours(1)
            android.app.DatePickerDialog(this@MainActivity,{_,y,m,d->
                android.app.TimePickerDialog(this@MainActivity,{_,h,min->
                    due=LocalDateTime.of(y,m+1,d,h,min).atZone(zone).toInstant().toEpochMilli();refreshDue()
                },initial.hour,initial.minute,true).show()
            },initial.year,initial.monthValue-1,initial.dayOfMonth).show()
        }})
        body.addView(Button(this).apply{this.text="Remover horário";setOnClickListener{due=0;refreshDue()}})
        val categories=com.deskdock.app.util.ReminderCategory.entries
        val category=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,categories.map{it.label});setSelection(categories.indexOf(com.deskdock.app.util.ReminderCategory.from(old?.category)).coerceAtLeast(0))}
        body.addView(TextView(this).apply{this.text="Categoria do alerta"});body.addView(category)
        val repeatKeys=com.deskdock.app.util.ReminderSchedule.repeats
        val repeat=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("Uma vez / anotação","Diariamente","Semanalmente","Mensalmente","Dias selecionados"));setSelection(repeatKeys.indexOf(old?.repeat ?: "once").coerceAtLeast(0))}
        body.addView(TextView(this).apply{this.text="Repetição"});body.addView(repeat)
        val days=listOf("Segunda","Terça","Quarta","Quinta","Sexta","Sábado","Domingo").mapIndexed{i,name->CheckBox(this).apply{this.text=name;isChecked=((old?.days ?: 127) and (1 shl i))!=0}}
        val dayRow=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;days.forEach{addView(it)}}
        body.addView(dayRow);dayRow.visibility=if(repeat.selectedItemPosition==4)View.VISIBLE else View.GONE
        repeat.onItemSelectedListener=object:android.widget.AdapterView.OnItemSelectedListener{
            override fun onItemSelected(parent:android.widget.AdapterView<*>?,v:View?,position:Int,id:Long){dayRow.visibility=if(position==4)View.VISIBLE else View.GONE}
            override fun onNothingSelected(parent:android.widget.AdapterView<*>?){}
        }
        val visual=CheckBox(this).apply{this.text="Destaque visual na tela";isChecked=old?.visual!=false}
        val sound=CheckBox(this).apply{this.text="Tocar som";isChecked=old?.sound!=false}
        body.addView(visual);body.addView(sound)
        val builder=AlertDialog.Builder(this).setTitle(if(old==null)"Novo lembrete / alerta" else "Editar lembrete").setView(ScrollView(this).apply{addView(body)}).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null)
        if(old!=null)builder.setNeutralButton("Excluir"){_,_->AlertDialog.Builder(this).setTitle("Excluir alerta?").setPositiveButton("Excluir"){_,_->notesStore.delete(old.id);refreshProductivity();syncReminder()}.setNegativeButton("Cancelar",null).show()}
        val dialog=builder.create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val value=text.text.toString().trim();val key=repeatKeys[repeat.selectedItemPosition]
            val mask=if(key=="days")days.mapIndexed{i,d->if(d.isChecked)1 shl i else 0}.sum() else 127
            try{notesStore.put(old?.id.orEmpty(),value,due,key,mask,sound.isChecked,visual.isChecked,categories[category.selectedItemPosition.coerceIn(categories.indices)].key);refreshProductivity();dialog.dismiss();if(due>0)requestNotificationPermission();syncReminder()}
            catch(e:com.deskdock.app.util.ReminderSchedule.Invalid){text.error=e.message;Toast.makeText(this,e.message,Toast.LENGTH_LONG).show()}
            catch(e:Exception){text.error="Falha ao salvar. Confira o diagnóstico."}
        }}
        dialog.show()
    }

    private fun infoMenu(){
        AlertDialog.Builder(this).setTitle("Informações e rede").setItems(arrayOf("Internet e Wi-Fi","Histórico de quedas","Fontes RSS","Futebol","Filtro e notificações")){_,i->when(i){
            0 -> form("Internet e Wi-Fi"){check("Medir conectividade e resposta HTTPS","module_network",true);check("Exibir intensidade Wi-Fi","module_wifi",true)}
            1 -> networkHistory()
            2 -> rssSettings()
            3 -> footballSettings()
            4 -> form("Notícias e futebol"){check("Ocultar notícias policiais e violentas","filter_news",true);check("Notificações do Corinthians (início, gols e fim de jogo)","football_alerts",true)}
        }}.setNegativeButton("Fechar",null).show()
    }
    private fun networkHistory(){
        val h=information.state.value.network
        val fmt=DateTimeFormatter.ofPattern("dd/MM HH:mm:ss")
        fun stamp(ms:Long)=Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(fmt)
        val msg=buildString{
            append("Medição a cada 30 s enquanto o DeskDock está ativo. A latência é o tempo de resposta HTTPS, não ping ICMP.\n")
            h.current?.let{append("\nÚltima amostra: "+stamp(it.at));append("\nResposta: "+(it.latency?.let{"$it ms"} ?: "indisponível"))}
            h.downSince?.let{append("\nSem conexão validada desde "+stamp(it))}
            append("\n\nÚltimas interrupções observadas (até 50):\n")
            if(h.outages.isEmpty())append("Nenhum registro")
            h.outages.asReversed().forEach{(start,end)->append("\n"+stamp(start)+" → "+stamp(end)+" · "+Agenda.duration(end-start))}
        }
        AlertDialog.Builder(this).setTitle("Histórico de conectividade").setMessage(msg).setPositiveButton("Fechar",null).setNeutralButton("Medir agora"){_,_->information.refreshNetwork()}.show()
    }
    private fun rssSettings(){
        val edit=EditText(this).apply{hint="https://.../rss";setText(prefs.getString("rss_urls",ProductivityLogic.DEFAULT_RSS));minLines=4;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE}
        val dialog=AlertDialog.Builder(this).setTitle("Fontes RSS").setMessage("Uma URL HTTPS por linha, até cinco fontes. As manchetes são atualizadas a cada 30 minutos.").setView(edit).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val urls=edit.text.toString().lines().map{it.trim()}.filter{it.isNotBlank()}.distinct()
            if(urls.size>5 || urls.any{!runCatching{val u=java.net.URL(it);u.protocol=="https" && u.userInfo==null && u.host.isNotBlank() && it.length<=2048}.getOrDefault(false)}){edit.error="Use até 5 URLs HTTPS válidas";return@setOnClickListener}
            prefs.edit().putString("rss_urls",urls.joinToString("\n")).putBoolean("module_rss",urls.isNotEmpty()).apply();information.configChanged();applySettings();dialog.dismiss()
        }}
        dialog.show()
    }
    private fun footballSettings(){
        AlertDialog.Builder(this).setTitle("Corinthians")
            .setMessage("Resultados, próximos jogos e classificação do Brasileirão Série A. Dados da ESPN via calendário do Corinthians e placares da liga, sem conta ou token. As manchetes do ge continuam disponíveis quando os placares falham.")
            .setPositiveButton("Atualizar"){_,_->prefs.edit().putBoolean("module_football",true).apply();applySettings();information.refreshFootball(true)}
            .setNeutralButton("Desativar"){_,_->prefs.edit().putBoolean("module_football",false).apply();applySettings()}
            .setNegativeButton("Fechar",null).show()
    }
    private fun openLink(url:String){
        val uri=runCatching{Uri.parse(url)}.getOrNull()
        if(uri==null || uri.scheme!="https" || uri.host.isNullOrBlank()){Toast.makeText(this,"Link inválido",Toast.LENGTH_SHORT).show();return}
        try{startActivity(Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE))}
        catch(e:ActivityNotFoundException){Toast.makeText(this,"Nenhum navegador disponível",Toast.LENGTH_SHORT).show()}
    }
    private fun closeLocalConfig(){
        localPending.set(false)
        approvalDialog?.dismiss();approvalDialog=null
        val d=localDialog;localDialog=null;d?.dismiss()
    }
    /** 3.12: o servidor vive no LocalServerService; a tela só garante que ele esteja iniciado. */
    private fun ensureLocalServer(){
        if(!localPassword.configured() || HealthMonitor.safeMode(this)){LocalServerService.stop(this);return}
        if(LocalServerBus.server?.isActive()!=true)LocalServerService.start(this)
    }
    private fun attachLocalServer(){
        LocalServerBus.onTasks={refreshTasks()}
        LocalServerBus.onNotes={refreshProductivity();syncReminder()}
        LocalServerBus.onWater={refreshWater()}
        LocalServerBus.proposer={json,complete->proposeFromWeb(json,complete)}
        LocalServerBus.restorer={bundle,complete->restoreFromWeb(bundle,complete)}
    }
    private fun detachLocalServer(){
        LocalServerBus.proposer=null;LocalServerBus.restorer=null;LocalServerBus.onTasks=null;LocalServerBus.onNotes=null;LocalServerBus.onWater=null
        closeLocalConfig()
    }
    /** Alterações gerais vindas do PC continuam exigindo aprovação física, com a tela do DeskDock aberta. */
    private fun proposeFromWeb(json:JSONObject,complete:(String)->Unit):Boolean{
        if(!localPending.compareAndSet(false,true))return false
        runOnUiThread{
            if(uiScope==null || isFinishing){localPending.set(false);complete("rejected");return@runOnUiThread}
            val before=SettingsBackup.snapshot(prefs)
            val changes=SettingsBackup.fields.filter{json.has(it.key) && json.get(it.key)!=before.opt(it.key)}
                .map{it.label+": "+before.opt(it.key)+" → "+json.get(it.key)}.toMutableList()
            if(json.has("module_order") && json.optString("module_order")!=before.optString("module_order"))changes.add("Nova ordem dos módulos")
            var outcome="rejected"
            val d=AlertDialog.Builder(this).setTitle("Aprovar configuração do PC?")
                .setMessage(if(changes.isEmpty())"Nenhuma alteração identificada." else changes.joinToString("\n"))
                .setPositiveButton("Aplicar"){_,_->
                    try{check(SettingsBackup.apply(prefs,json));applySettings();outcome="applied";Toast.makeText(this,"Configurações aplicadas",Toast.LENGTH_SHORT).show()}
                    catch(e:Exception){outcome="failed";HealthMonitor.record(this,"Configuração local",e);Toast.makeText(this,"Falha ao aplicar",Toast.LENGTH_LONG).show()}
                }.setNegativeButton("Rejeitar",null).create()
            d.setOnDismissListener{localPending.set(false);complete(outcome);if(approvalDialog===d)approvalDialog=null}
            approvalDialog=d;d.show()
            uiScope?.launch{delay(120_000L);if(approvalDialog===d && d.isShowing)d.dismiss()}
        }
        return true
    }
    private fun openLocalConfig(){
        ensureLocalServer()
        val active=localPassword.configured()
        val d=AlertDialog.Builder(this).setTitle("Acesso pelo computador")
            .setMessage((LocalServerService.address() ?: if(active)"Iniciando · aguardando Wi-Fi" else "Cadastre uma senha para habilitar")+"\n\nAcesso contínuo enquanto houver Wi-Fi, inclusive com a tela apagada ou o DeskDock em segundo plano; uma notificação fixa indica que o servidor está ativo. O login no navegador vale 12 horas, mesmo se o app reiniciar. Tarefas, lembretes e hidratação não precisam de confirmação; configurações gerais pedem aprovação com a tela do DeskDock aberta. HTTP não criptografado: use somente rede privada de confiança e uma senha exclusiva. No MIUI, deixe a economia de bateria do DeskDock em \"Sem restrições\" e a inicialização automática ativa.")
            .setPositiveButton(if(active)"Trocar senha" else "Cadastrar senha"){_,_->passwordDialog()}
            .setNegativeButton("Fechar",null)
        if(active)d.setNeutralButton("Desativar"){_,_->AlertDialog.Builder(this).setTitle("Desativar acesso pelo PC?").setPositiveButton("Desativar"){_,_->closeLocalConfig();localPassword.clear();WebSessions(this).clear();LocalServerService.stop(this)}.setNegativeButton("Cancelar",null).show()}
        d.show()
    }
    private fun passwordDialog(){
        val first=EditText(this).apply{hint="Senha exclusiva (8 a 128 caracteres)";inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD}
        val second=EditText(this).apply{hint="Repita a senha";inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD}
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8);addView(first);addView(second)}
        val d=AlertDialog.Builder(this).setTitle("Senha de acesso local").setView(body).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create()
        d.setOnShowListener{d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val pass=first.text.toString()
            if(pass.length !in 8..128 || pass!=second.text.toString()){first.error="Senha de 8 a 128 caracteres; confirme corretamente";return@setOnClickListener}
            try{localPassword.set(pass);WebSessions(this).clear();LocalServerBus.server?.close();closeLocalConfig();ensureLocalServer();d.dismiss();openLocalConfig()}catch(e:Exception){first.error="Não foi possível salvar a senha"}
        }};d.show()
    }
    private fun refreshTasks(){runCatching{dashboard.updateTasks(taskStore.load())}.onFailure{HealthMonitor.record(this,"Tarefas",it)}}
    private fun taskMenu(){
        val items=runCatching{TaskStore.ordered(taskStore.load())}.getOrDefault(emptyList())
        val rows=listOf("Adicionar tarefa")+items.map{(if(it.done)"Concluída · " else "")+it.title+(if(it.due.isBlank())"" else " · "+it.due)}
        AlertDialog.Builder(this).setTitle("Quadro de tarefas").setItems(rows.toTypedArray()){_,i->
            if(i==0)editTask(null)else{
                val t=items[i-1]
                AlertDialog.Builder(this).setTitle(t.title).setItems(arrayOf(if(t.done)"Reabrir" else "Concluir","Editar","Excluir")){_,j->
                    when(j){0->{taskStore.toggle(t.id);refreshTasks();taskMenu()};1->editTask(t);2->AlertDialog.Builder(this).setTitle("Excluir tarefa?").setPositiveButton("Excluir"){_,_->taskStore.delete(t.id);refreshTasks();taskMenu()}.setNegativeButton("Cancelar",null).show()}
                }.setNegativeButton("Fechar",null).show()
            }
        }.setNegativeButton("Fechar",null).show()
    }
    private fun editTask(t:DockTask?){
        val title=EditText(this).apply{hint="Tarefa";setText(t?.title.orEmpty())}
        val priority=Spinner(this).apply{adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("Baixa","Normal","Alta"));setSelection(t?.priority ?: 1)}
        val due=EditText(this).apply{hint="Prazo opcional AAAA-MM-DD";setText(t?.due.orEmpty());setSingleLine()}
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8);addView(title);addView(priority);addView(due)}
        val d=AlertDialog.Builder(this).setTitle("Tarefa").setView(body).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create()
        d.setOnShowListener{d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            try{taskStore.put(t?.id.orEmpty(),title.text.toString(),priority.selectedItemPosition,due.text.toString().trim());refreshTasks();d.dismiss();taskMenu()}catch(e:Exception){title.error="Confira título, prazo e limite de 200 tarefas"}
        }};d.show()
    }
    private fun confirmSkip(event:CalendarEvent){
        if(event.instanceKey.isBlank())return
        AlertDialog.Builder(this).setTitle("Ignorar no DeskDock?").setMessage(event.title+"\nO calendário original não será alterado.")
            .setPositiveButton("Ignorar"){_,_->skips.set(event.instanceKey,true);controller.refreshCalendar()}.setNegativeButton("Cancelar",null).show()
    }
    private fun weeklyAgenda(){
        val state=controller.state.value
        val zone=ZoneId.systemDefault();val today=LocalDate.now()
        val events=state.weekEvents
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,12,20,12)}
        if(state.calendar.error!=null)body.addView(TextView(this).apply{text=state.calendar.error})
        for(i in 0..6){
            val date=today.plusDays(i.toLong());val start=date.atStartOfDay(zone).toInstant().toEpochMilli();val end=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            body.addView(TextView(this).apply{text=date.format(DateTimeFormatter.ofPattern("EEEE · dd/MM",java.util.Locale("pt","BR")));textSize=18f;setPadding(0,12,0,4)})
            val day=events.filter{DashboardLayout.overlaps(it.startMillis,it.endMillis,start,end)}
            if(day.isEmpty())body.addView(TextView(this).apply{text="Sem compromissos"})
            day.forEach{event->body.addView(Button(this).apply{isAllCaps=false;text=(if(event.allDay)"Dia todo" else Instant.ofEpochMilli(event.startMillis).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm")))+" · "+event.title;setOnClickListener{confirmSkip(event)}})}
        }
        AlertDialog.Builder(this).setTitle("Agenda semanal · toque para ignorar").setView(ScrollView(this).apply{addView(body)}).setPositiveButton("Fechar",null).setNeutralButton("Ignoradas ("+state.ignoredEvents.size+")"){_,_->ignoredMeetings()}.show()
    }
    private fun ignoredMeetings(){
        val events=controller.state.value.ignoredEvents
        AlertDialog.Builder(this).setTitle("Reuniões ignoradas").setItems(events.map{it.title}.toTypedArray()){_,i->skips.set(events[i].instanceKey,false);controller.refreshCalendar()}.setNeutralButton("Restaurar todas"){_,_->skips.keys().forEach{skips.set(it,false)};controller.refreshCalendar()}.setNegativeButton("Fechar",null).show()
    }
    override fun dispatchTouchEvent(event:android.view.MotionEvent):Boolean{
        if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN){
            lastInput=android.os.SystemClock.elapsedRealtime()
            if(saverView!=null){gestureTracking=false;hideSaver();return true}
            gestureX=event.x;gestureY=event.y
            gestureTracking=settings.swipePages && sheet==null && !camera.isOpen() && mosaic==null && radarDialog==null && alertOverlay==null && morningOverlay==null && hasWindowFocus() && availablePages().size>1
        }
        if(event.pointerCount>1 || event.actionMasked==android.view.MotionEvent.ACTION_CANCEL)gestureTracking=false
        if(gestureTracking && event.actionMasked==android.view.MotionEvent.ACTION_MOVE){
            val dx=event.x-gestureX;val dy=event.y-gestureY
            val threshold=72*resources.displayMetrics.density
            if(kotlin.math.abs(dy)>threshold && kotlin.math.abs(dy)>kotlin.math.abs(dx))gestureTracking=false
            if(kotlin.math.abs(dx)>threshold && kotlin.math.abs(dx)>1.7f*kotlin.math.abs(dy)){
                gestureTracking=false
                val cancel=android.view.MotionEvent.obtain(event);cancel.action=android.view.MotionEvent.ACTION_CANCEL;super.dispatchTouchEvent(cancel);cancel.recycle()
                val pages=availablePages();val at=pages.indexOf(pageIndex).coerceAtLeast(0)
                pageIndex=pages[(at+(if(dx<0)1 else pages.size-1))%pages.size];dashboard.setPage(pageIndex);restartRotation(false);syncMini()
                return true
            }
        }
        if(event.actionMasked==android.view.MotionEvent.ACTION_UP)gestureTracking=false
        return super.dispatchTouchEvent(event)
    }
    private fun overlay(title:String,subtitle:String,body:LinearLayout):FrameLayout{
        val v=FrameLayout(this).apply{setBackgroundColor(Color.rgb(9,15,24));elevation=40f;isClickable=true}
        val col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER;setPadding(32,20,32,20)}
        col.addView(TextView(this).apply{text=title;textSize=18f;setTextColor(Color.rgb(148,180,220));gravity=Gravity.CENTER})
        col.addView(TextView(this).apply{text=subtitle;textSize=14f;setTextColor(Color.LTGRAY);gravity=Gravity.CENTER;setPadding(0,8,0,8)})
        col.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        v.addView(col,FrameLayout.LayoutParams(-1,-1));return v
    }
    private fun overlayButton(text:String,action:()->Unit)=Button(this).apply{this.text=text;isAllCaps=false;setOnClickListener{action()}}
    private fun dismissReminder(){alertOverlay?.let{root.removeView(it)};alertOverlay=null;alertKey=""}
    private fun syncReminder(){
        if(uiScope==null || HealthMonitor.safeMode(this))return
        val n=notesStore.pending().firstOrNull()
        if(n==null){if(alertOverlay!=null){dismissReminder();syncMini()};return}
        if(!hasWindowFocus() || camera.isOpen() || mosaic!=null || radarDialog!=null)return
        val key=n.id+":"+n.pendingAt+":"+n.text+":"+n.category+":"+settings.accent
        if(alertKey==key && alertOverlay!=null)return
        dismissBrief();dismissReminder();hideSaver();stopMini()
        fun resolve(snooze:Boolean){
            runCatching{if(snooze)notesStore.snooze(n.id) else notesStore.acknowledge(n.id)}
                .onSuccess{dismissReminder();refreshProductivity();syncReminder();syncMini()}
                .onFailure{HealthMonitor.record(this,"Alerta",it);Toast.makeText(this,"Não foi possível atualizar o lembrete.",Toast.LENGTH_SHORT).show()}
        }
        val v=com.deskdock.app.ui.ReminderOverlay(this,n,settings.accent,settings.animations,onComplete={resolve(false)},onSnooze={resolve(true)},onDismiss={resolve(false)})
        alertKey=key;alertOverlay=v
        root.addView(v,FrameLayout.LayoutParams(-1,-1))
    }

    private fun dismissBrief(){briefJob?.cancel();briefJob=null;morningOverlay?.let{root.removeView(it)};morningOverlay=null}
    // ===== 3.17: modo reunião, notificações do Corinthians e resumo de fim de expediente =====
    private var lastFootball:com.deskdock.app.data.FootballInfo?=null
    /** Reunião em andamento na agenda do dia (dados válidos de hoje). */
    private fun inMeeting():Boolean{
        val st=controller.state.value
        return settings.agenda && st.agendaDate==LocalDate.now().toString() && st.calendar.error==null && Agenda.active(st.events,System.currentTimeMillis()).isNotEmpty()
    }
    private fun goals(score:String?)=score?.split("×")?.sumOf{it.trim().toIntOrNull() ?: 0} ?: 0
    private fun footballAlerts(old:com.deskdock.app.data.FootballInfo?,new:com.deskdock.app.data.FootballInfo?){
        if(old==null || new==null || !settings.football || !settings.footballAlerts || HealthMonitor.safeMode(this))return
        val quiet=inMeeting()
        fun abbr(name:String,a:String)=a.ifBlank{name.take(3)}.uppercase(java.util.Locale("pt","BR"))
        fun line(m:com.deskdock.app.data.FootballMatch)=abbr(m.home,m.homeAbbr)+" "+(m.score ?: "0 × 0")+" "+abbr(m.away,m.awayAbbr)
        val o=old.live;val n=new.live
        when{
            n!=null && (o==null || o.id!=n.id) -> DockAutomation.notify(this,80,"Começou · "+n.competition,n.home+" × "+n.away,!quiet)
            n!=null && o!=null && goals(n.score)>goals(o.score) -> DockAutomation.notify(this,80,"Gol · "+line(n),listOf(n.clock,n.competition).filter{it.isNotBlank()}.joinToString(" · "),!quiet)
            n==null && o!=null -> new.matches.firstOrNull{it.id==o.id && it.status=="FINISHED"}?.let{DockAutomation.notify(this,80,"Fim de jogo · "+it.competition,line(it),!quiet)}
        }
    }
    private fun rainSoonAlert(s:DashboardState){
        val r=s.rainSoon
        if(!settings.weather || !settings.nowcastAlert || r==null || r.error!=null)return
        if(r.minutes==null){if(prefs.contains("nowcast_episode"))prefs.edit().remove("nowcast_episode").apply();return}
        if(prefs.getLong("nowcast_episode",0L)!=0L)return
        prefs.edit().putLong("nowcast_episode",r.checkedAt).apply()
        val place=if(s.location.startsWith("Pirituba"))"Pirituba" else "sua região"
        DockAutomation.notify(this,81,if(r.minutes<=5)"Chuva chegando · "+place else "Chuva em ~"+r.minutes+" min · "+place,
            "Previsão experimental do radar (LibreWXR)"+(r.intensity?.let{", intensidade aproximada $it"} ?: "")+". Não é alerta oficial.",!inMeeting())
    }
    private fun checkEveningBrief(){
        if(!settings.eveningBrief || settings.start>=settings.end || HealthMonitor.safeMode(this) || !hasWindowFocus() || sheet!=null || camera.isOpen() || mosaic!=null || radarDialog!=null || alertOverlay!=null || morningOverlay!=null)return
        val now=ZonedDateTime.now()
        val end=now.toLocalDate().atTime(settings.end,0).atZone(now.zone)
        if(now.isBefore(end) || now.isAfter(end.plusHours(2)))return
        if(!WorkSchedule.allowed(now.toLocalDate(),settings.weekendsOff,settings.holidaysOff,settings.spHolidays))return
        val key=now.toLocalDate().toString()
        if(prefs.getString("evening_day","")==key || inMeeting())return
        prefs.edit().putString("evening_day",key).apply();showEveningBrief()
    }
    private fun showBrief(){
        val now=ZonedDateTime.now()
        if(settings.start<settings.end && now.hour>=settings.end)showEveningBrief() else showMorningBrief()
    }
    private fun showEveningBrief(){
        if(alertOverlay!=null)return
        dismissBrief();hideSaver();stopMini()
        val state=controller.state.value;val now=ZonedDateTime.now();val today=now.toLocalDate();val tomorrow=today.plusDays(1)
        val fmt=DateTimeFormatter.ofPattern("HH:mm")
        val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        fun section(t:String,lines:String){content.addView(TextView(this).apply{text=t;textSize=14f;setTextColor(Color.rgb(148,180,220));setPadding(0,8,0,3)});content.addView(TextView(this).apply{text=lines;textSize=18f;setTextColor(Color.WHITE)})}
        val events=state.tomorrowEvents.sortedWith(compareBy<CalendarEvent>{if(it.allDay)0 else 1}.thenBy{it.startMillis})
        section("AMANHÃ · "+tomorrow.format(DateTimeFormatter.ofPattern("EEEE, dd/MM",java.util.Locale("pt","BR"))),
            if(state.agendaDate!=today.toString() || state.calendar.error!=null)"Agenda não atualizada" else events.take(6).joinToString("\n"){e->(if(e.allDay)"Dia todo" else Instant.ofEpochMilli(e.startMillis).atZone(now.zone).format(fmt))+" · "+e.title}.ifBlank{"Sem compromissos"})
        val pending=TaskStore.ordered(taskStore.load()).filter{!it.done}
        val overdue=pending.count{it.due.isNotBlank() && it.due<today.toString()}
        section("TAREFAS PENDENTES",if(pending.isEmpty())"Nenhuma" else pending.size.toString()+" pendentes · "+overdue+" atrasadas\n"+pending.take(4).joinToString("\n"){"• "+it.title})
        val start=tomorrow.atStartOfDay(now.zone).toInstant().toEpochMilli();val endMs=tomorrow.plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
        section("LEMBRETES DE AMANHÃ",notesStore.load().filter{!it.notified && it.due in start until endMs}.take(5).joinToString("\n"){Instant.ofEpochMilli(it.due).atZone(now.zone).format(fmt)+" · "+it.text}.ifBlank{"Nenhum programado"})
        val day=state.weather?.nextDays?.firstOrNull()
        section("CLIMA AMANHÃ",if(day==null)"Previsão indisponível" else "Mín. "+(day.minC ?: "—")+"° · Máx. "+(day.maxC ?: "—")+"° · Chuva "+(day.rainChance?.let{"$it%"} ?: "—"))
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(12,4,12,4)}
        body.addView(ScrollView(this).apply{addView(content)},LinearLayout.LayoutParams(-1,0,1f));body.addView(overlayButton("Voltar ao painel"){dismissBrief();syncMini()})
        val v=overlay("FIM DO EXPEDIENTE",today.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),body);morningOverlay=v;root.addView(v,FrameLayout.LayoutParams(-1,-1))
        briefJob=uiScope?.launch{delay(settings.briefSeconds*1000L);dismissBrief();syncMini()}
    }
    private fun checkMorningBrief(){
        if(!settings.morningBrief || HealthMonitor.safeMode(this) || !hasWindowFocus() || camera.isOpen() || mosaic!=null || radarDialog!=null || alertOverlay!=null || morningOverlay!=null)return
        val now=ZonedDateTime.now()
        if(!settings.working(now) || now.hour!=settings.start || now.minute>=30)return
        val key=now.toLocalDate().toString()
        if(prefs.getString("brief_day","")==key)return
        val state=controller.state.value
        if(settings.agenda && state.calendar.loading)return
        if(settings.agenda && state.calendar.updated==null && state.calendar.error==null)return
        if(ProductivityLogic.meetingPriority(state.events,System.currentTimeMillis(),state.calendar.updated!=null && state.calendar.error==null))return
        prefs.edit().putString("brief_day",key).apply();showMorningBrief()
    }
    private fun showMorningBrief(){
        if(alertOverlay!=null)return
        dismissBrief();hideSaver();stopMini()
        val state=controller.state.value;val now=ZonedDateTime.now();val date=now.toLocalDate()
        val start=date.atStartOfDay(now.zone).toInstant().toEpochMilli();val end=date.plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
        val events=state.weekEvents.filter{DashboardLayout.overlaps(it.startMillis,it.endMillis,start,end)}
        val items=taskStore.load().filter{!it.done}
        val overdue=items.count{it.due.isNotBlank() && it.due<date.toString()}
        val upcoming=notesStore.load().filter{!it.notified && it.due in start until end}
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(12,4,12,4)}
        val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        fun section(t:String,lines:String){content.addView(TextView(this).apply{text=t;textSize=14f;setTextColor(Color.rgb(148,180,220));setPadding(0,8,0,3)});content.addView(TextView(this).apply{text=lines;textSize=18f;setTextColor(Color.WHITE)})}
        section("AGENDA",if(state.agendaDate!=date.toString() || state.calendar.error!=null)"Agenda não atualizada" else events.take(8).joinToString("\n"){e->(if(e.allDay)"Dia todo" else Instant.ofEpochMilli(e.startMillis).atZone(now.zone).format(DateTimeFormatter.ofPattern("HH:mm")))+" · "+e.title}.ifBlank{"Sem compromissos"})
        section("TAREFAS",items.size.toString()+" pendentes · "+overdue+" atrasadas")
        section("LEMBRETES",upcoming.take(6).joinToString("\n"){Instant.ofEpochMilli(it.due).atZone(now.zone).format(DateTimeFormatter.ofPattern("HH:mm"))+" · "+it.text}.ifBlank{"Nenhum programado"})
        val w=state.weather
        section("CLIMA",if(w==null || System.currentTimeMillis()-w.updatedAtMillis>45*60_000L)"Previsão não atualizada" else "Mín. "+(w.todayMinC ?: "—")+"° · Máx. "+(w.todayMaxC ?: "—")+"° · Chuva "+(w.rainChance?.let{"$it%"} ?: "—")+"\n"+WeatherWarnings.upcoming(w.hourly,System.currentTimeMillis()).joinToString(" · "){it.kind})
        body.addView(ScrollView(this).apply{addView(content)},LinearLayout.LayoutParams(-1,0,1f));body.addView(overlayButton("Voltar ao painel"){dismissBrief();syncMini()})
        val v=overlay("RESUMO DO EXPEDIENTE",date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),body);morningOverlay=v;root.addView(v,FrameLayout.LayoutParams(-1,-1))
        briefJob=uiScope?.launch{delay(settings.briefSeconds*1000L);dismissBrief();syncMini()}
    }
    private fun hideSaver(){saverView?.let{root.removeView(it)};saverView=null;saverClock=null;if(::settings.isInitialized && ::root.isInitialized)brightness(System.currentTimeMillis())}
    private fun updateSaver(){
        val state=controller.state.value;val now=System.currentTimeMillis()
        val warning=settings.rainAlert && state.weather?.let{now-it.updatedAtMillis<45*60_000 && WeatherWarnings.upcoming(it.hourly,now).isNotEmpty()}==true
        val meeting=settings.agenda && state.calendar.error==null && state.agendaDate==LocalDate.now().toString() && ProductivityLogic.meetingPriority(state.events,now,state.calendar.updated!=null)
        val allowed=settings.saver && sheet==null && alertOverlay==null && morningOverlay==null && !camera.isOpen() && mosaic==null && radarDialog==null && hasWindowFocus() && !meeting && !warning && !settings.sleep
        if(!allowed){if(saverView!=null)hideSaver();return}
        if(android.os.SystemClock.elapsedRealtime()-lastInput<settings.saverMinutes*60_000L)return
        if(saverView==null){
            stopMini()
            val v=FrameLayout(this).apply{setBackgroundColor(Color.BLACK);elevation=30f}
            val clock=TextView(this).apply{textSize=56f;setTextColor(Color.rgb(174,190,211));gravity=Gravity.CENTER}
            v.addView(clock,FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));root.addView(v,FrameLayout.LayoutParams(-1,-1));saverView=v;saverClock=clock
        }
        saverClock?.apply{text=ZonedDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm"));val step=(now/60_000%9).toInt();translationX=(step%3-1)*30f;translationY=(step/3-1)*20f}
        window.attributes=window.attributes.apply{screenBrightness=.08f}
    }
    private fun maintenanceMenu(){
        val options=arrayOf("Exportar backup completo (sem câmeras e senha)","Restaurar backup","Verificar atualização")
        AlertDialog.Builder(this).setTitle("Backup e atualização").setItems(options){_,i->
            when(i){
                0 -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"DeskDock-backup-"+LocalDate.now()+".json"),61)
                1 -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE),62)
                2 -> checkUpdate()
            }
        }.setNegativeButton("Fechar",null).show()
    }
    @Deprecated("Android 8 compatibility")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==64){val bitmap=pendingSnapshot;pendingSnapshot=null;if(bitmap!=null){try{if(resultCode==RESULT_OK){val uri=data?.data ?: error("Arquivo ausente");contentResolver.openOutputStream(uri)?.use{check(bitmap.compress(Bitmap.CompressFormat.JPEG,90,it))} ?: error("Arquivo indisponível");Toast.makeText(this,"Imagem salva",Toast.LENGTH_SHORT).show()}}catch(e:Exception){HealthMonitor.record(this,"Snapshot",e);Toast.makeText(this,"Falha ao salvar imagem",Toast.LENGTH_LONG).show()}finally{bitmap.recycle()}};return}
        if(requestCode==63){if(packageManager.canRequestPackageInstalls())pendingUpdate?.let{file->runCatching{installUpdate(file)}.onFailure{HealthMonitor.record(this,"Instalador",it)}};pendingUpdate=null;return}
        if(resultCode!=RESULT_OK)return
        val uri=data?.data ?: return
        if(requestCode==61){
            try{
                contentResolver.openOutputStream(uri,"wt")?.use{it.write(com.deskdock.app.data.BackupBundle.encode(applicationContext).toByteArray(Charsets.UTF_8))} ?: error("Arquivo indisponível")
                Toast.makeText(this,"Backup salvo",Toast.LENGTH_SHORT).show()
            }catch(e:Exception){HealthMonitor.record(this,"Backup",e);Toast.makeText(this,"Falha ao exportar",Toast.LENGTH_LONG).show()}
        }else if(requestCode==62){
            try{
                val raw=contentResolver.openInputStream(uri)?.use{input->
                    val out=java.io.ByteArrayOutputStream();val b=ByteArray(4096)
                    while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<=400_000);out.write(b,0,n)};out.toString("UTF-8")
                } ?: error("Arquivo indisponível")
                val bundle=com.deskdock.app.data.BackupBundle.decode(raw)
                AlertDialog.Builder(this).setTitle("Restaurar backup?").setMessage("Será substituído: "+bundle.summary()+".\n\nCâmeras, senha de acesso e permissões permanecem como estão.")
                    .setPositiveButton("Restaurar"){_,_->applyBundle(bundle)}.setNegativeButton("Cancelar",null).show()
            }catch(e:Exception){HealthMonitor.record(this,"Backup",e);Toast.makeText(this,"Backup inválido ou incompatível",Toast.LENGTH_LONG).show()}
        }
    }
    /** quiet=true: verificação automática (no máximo a cada 12 h); só aparece algo se houver versão nova. */
    private fun checkUpdate(quiet:Boolean=false){
        if(updating)return
        val scope=uiScope ?: return
        if(quiet && (HealthMonitor.safeMode(this) || System.currentTimeMillis()-prefs.getLong("update_checked_at",0L)<12*3_600_000L))return
        updating=true
        prefs.edit().putLong("update_checked_at",System.currentTimeMillis()).apply()
        if(!quiet)Toast.makeText(this,"Verificando versões oficiais…",Toast.LENGTH_SHORT).show()
        scope.launch{
            try{
                val repo=UpdateRepository(applicationContext)
                val release=withContext(Dispatchers.IO){repo.latest()}
                if(release==null){if(!quiet)AlertDialog.Builder(this@MainActivity).setTitle("Atualização").setMessage("Você já está na versão mais recente.").setPositiveButton("Fechar",null).show()}
                else AlertDialog.Builder(this@MainActivity).setTitle("Versão "+release.version+" disponível").setMessage("O DeskDock baixa o APK (cerca de "+(release.size/1_000_000)+" MB), confere pacote, versão e assinatura e abre o instalador do Android. Suas configurações são mantidas.")
                    .setPositiveButton("Atualizar agora"){_,_->downloadUpdate(repo,release)}.setNegativeButton("Depois",null).show()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){HealthMonitor.record(this@MainActivity,"Atualização",e);if(!quiet)Toast.makeText(this@MainActivity,"Não foi possível consultar atualizações",Toast.LENGTH_LONG).show()}
            finally{updating=false}
        }
    }
    private fun downloadUpdate(repo:UpdateRepository,release:UpdateRepository.Release){
        val scope=uiScope ?: return
        if(updating)return
        updating=true
        Toast.makeText(this,"Baixando e verificando APK…",Toast.LENGTH_LONG).show()
        scope.launch{
            try{val file=withContext(Dispatchers.IO){repo.download(release)};installUpdate(file)}
            catch(e:CancellationException){throw e}
            catch(e:Exception){HealthMonitor.record(this@MainActivity,"Atualização",e);AlertDialog.Builder(this@MainActivity).setTitle("Atualização não instalada").setMessage("Etapa que falhou: "+(e.message?.take(160) ?: e.javaClass.simpleName)+"\n\nNada foi alterado no app instalado. APKs com assinatura diferente nunca são instalados.").setPositiveButton("Fechar",null).show()}
            finally{updating=false}
        }
    }
    private fun installUpdate(file:File){
        if(!packageManager.canRequestPackageInstalls()){
            pendingUpdate=file
            startActivityForResult(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+packageName)),63);return
        }
        check(file.canonicalFile==File(cacheDir,"updates/update.apk").canonicalFile && file.isFile)
        val uri=Uri.parse("content://"+packageName+".updates/update.apk")
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    private fun healthMenu(){
        val m=metrics
        val detail=if(m==null)"Coletando métricas" else "RAM (PSS): "+m.pssMb+" MB\nHeap Java: "+m.heapMb+" MB\nCPU (capacidade total): "+(m.cpu?.let{String.format(java.util.Locale("pt","BR"),"%.1f%%",it)} ?: "—")
        val safe=HealthMonitor.safeMode(this)
        AlertDialog.Builder(this).setTitle("Estabilidade e recuperação\n"+detail+"\nModo seguro: "+(if(safe)"ativo" else "inativo"))
            .setItems(arrayOf("Histórico local de falhas","Limpar histórico",if(safe)"Sair do modo seguro" else "Ativar modo seguro")){_,i->
                when(i){
                    0 -> {val view=TextView(this).apply{text=HealthMonitor.history(this@MainActivity);setPadding(18,12,18,12);setTextIsSelectable(true)}
                        AlertDialog.Builder(this).setTitle("Histórico de falhas").setView(ScrollView(this).apply{addView(view)}).setPositiveButton("Fechar",null).show()}
                    1 -> {HealthMonitor.clear(this);healthMenu()}
                    2 -> {HealthMonitor.setSafe(this,!safe);camera.stopSession();applySettings();healthMenu()}
                }
            }.setNegativeButton("Fechar",null).show()
    }
    private fun layoutSettings() {
        val saved=DockSettings.read(prefs)
        var order=saved.order.toList()
        val right=saved.rightModules.toMutableSet()
        val sizes=saved.sizes.toMutableMap()
        var page=dashboard.page().coerceIn(ProductivityLogic.names.indices)
        var chosen:DockModule?=null
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,12)}
        val tabs=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        val stage=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.TOP;setBackgroundColor(Color.BLACK);setPadding(8,8,8,8)}
        val controls=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        body.addView(TextView(this).apply{text="Escolha um painel e toque em um módulo. O tamanho altera os textos. Prévia esquemática, não escala exata.";setPadding(0,0,0,12)})
        body.addView(tabs);body.addView(stage);body.addView(controls)
        fun enabled(m:DockModule)=when(m){
            DockModule.CLOCK->true;DockModule.WEATHER,DockModule.FORECAST->saved.weather;DockModule.AGENDA->saved.agenda
            DockModule.FX->saved.fx;DockModule.TIMER->saved.timer;DockModule.WORLD->saved.world;DockModule.NOTES->saved.notes
            DockModule.WORK->saved.workProgress;DockModule.NETWORK->saved.network||saved.wifi;DockModule.RSS->saved.rss;DockModule.FOOTBALL->saved.football;DockModule.TASKS->saved.tasks;DockModule.WEEK->saved.week;DockModule.HYDRATION->saved.hydration
        }
        fun dp(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
        fun draw(){
            tabs.removeAllViews();stage.removeAllViews();controls.removeAllViews()
            ProductivityLogic.names.forEachIndexed{i,title->
                tabs.addView(Button(this).apply{text=title;isEnabled=i!=page;setOnClickListener{page=i;chosen=null;draw()}},LinearLayout.LayoutParams(0,-2,1f))
            }
            val group=ProductivityLogic.groups[page]
            val placement=DashboardLayout.place(order,right,group)
            fun column(title:String,list:List<DockModule>){
                val col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(4),0,dp(4),0)}
                col.addView(TextView(this).apply{text=title;setTextColor(Color.LTGRAY);gravity=Gravity.CENTER;textSize=12f})
                if(list.isEmpty())col.addView(TextView(this).apply{text="Vazia";gravity=Gravity.CENTER;setPadding(0,dp(12),0,dp(12))})
                list.forEach{m->
                    val size=sizes[m] ?: 100
                    val item=TextView(this).apply{
                        text=m.title+" · "+size+"%"+(if(enabled(m))"" else " · desativado")
                        textSize=13f*size/100f;setTextColor(if(enabled(m))Color.WHITE else Color.LTGRAY)
                        setPadding(dp(8),dp(9),dp(8),dp(9))
                        background=android.graphics.drawable.GradientDrawable().apply{
                            setColor(if(chosen==m)Color.rgb(36,61,93) else Color.rgb(24,31,42))
                            cornerRadius=dp(7).toFloat()
                            setStroke(dp(1),if(chosen==m)Color.rgb(134,184,255) else Color.rgb(60,69,81))
                        }
                        setOnClickListener{chosen=m;draw()}
                    }
                    col.addView(item,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
                }
                stage.addView(col,LinearLayout.LayoutParams(0,-2,1f))
            }
            column("ESQUERDA",placement.left);column("DIREITA",placement.right)
            val m=chosen ?: return
            if(m !in group)return
            val current=if(m in right)placement.right else placement.left
            val pos=current.indexOf(m)
            controls.addView(TextView(this).apply{text=m.title+" · "+(if(m in right)"Direita" else "Esquerda");textSize=18f;setPadding(0,dp(10),0,0)})
            val actions=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            fun action(title:String,enabled:Boolean=true,run:()->Unit){
                actions.addView(Button(this).apply{text=title;isEnabled=enabled;setOnClickListener{run();draw()}},LinearLayout.LayoutParams(0,-2,1f))
            }
            action("↑ Subir",pos>0){order=DashboardLayout.move(order,m,current,-1)}
            action("↓ Descer",pos<current.lastIndex){order=DashboardLayout.move(order,m,current,1)}
            action(if(m in right)"← Esquerda" else "Direita →"){if(m in right)right.remove(m) else right.add(m)}
            controls.addView(actions)
            val sizeLabel=TextView(this).apply{text="Tamanho do texto: "+(sizes[m] ?: 100)+"%"}
            controls.addView(sizeLabel)
            controls.addView(SeekBar(this).apply{
                max=50;progress=(sizes[m] ?: 100)-75
                setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                    override fun onStartTrackingTouch(seekBar:SeekBar?)=Unit
                    override fun onStopTrackingTouch(seekBar:SeekBar?){draw()}
                    override fun onProgressChanged(seekBar:SeekBar?,progress:Int,fromUser:Boolean){sizes[m]=progress+75;sizeLabel.text="Tamanho do texto: "+(progress+75)+"%"}
                })
            })
            controls.addView(TextView(this).apply{text="Relógio e expediente compartilham posição e tamanho entre os painéis.";textSize=12f})
        }
        draw()
        val dialog=AlertDialog.Builder(this).setTitle("Organizar painéis").setView(ScrollView(this).apply{addView(body)})
            .setPositiveButton("Salvar"){_,_->
                val edit=prefs.edit().putString("module_order",order.joinToString(","){it.name})
                DockModule.entries.forEach{edit.putBoolean("right_"+it.name,it in right).putInt("size_"+it.name,sizes[it] ?: 100)}
                edit.apply();applySettings()
            }.setNeutralButton("Restaurar padrão",null).setNegativeButton("Cancelar",null).create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener{
            order=DashboardLayout.defaultOrder;right.clear();right.addAll(DashboardLayout.defaultRight);sizes.clear();draw()
        }}
        dialog.show();dialog.window?.setLayout(-1,-1)
    }
    // ===== 3.16: Ajustes em tela cheia no visual do painel =====
    private var sheet:FrameLayout?=null
    private fun dpi(v:Int)=(v*resources.displayMetrics.density+.5f).toInt()
    private val uiFg=Color.rgb(236,239,244)
    private val uiMuted=Color.rgb(154,166,180)
    private val uiLabel=Color.rgb(135,147,162)
    private val uiPanel=Color.rgb(14,19,26)
    private val uiStroke=Color.rgb(28,36,48)
    private fun uiAccent()=when(if(::settings.isInitialized)settings.accent else 0){1->Color.rgb(118,176,247);2->Color.rgb(229,179,113);3->Color.rgb(193,169,247);4->Color.rgb(238,152,157);5->Color.rgb(224,229,235);else->Color.rgb(141,180,232)}
    private fun roundRect(fill:Int,radius:Int,line:Int?=null)=android.graphics.drawable.GradientDrawable().apply{setColor(fill);cornerRadius=dpi(radius).toFloat();if(line!=null)setStroke(dpi(1),line)}
    private fun uiText(value:String,size:Float,color:Int,medium:Boolean=false)=TextView(this).apply{
        text=value;textSize=size;setTextColor(color);includeFontPadding=false
        typeface=android.graphics.Typeface.create(if(medium)"sans-serif-medium" else "sans-serif",android.graphics.Typeface.NORMAL)
    }
    private fun closeSheet(){sheet?.let{root.removeView(it)};sheet=null;if(uiScope!=null)dashboard.post{syncMini()}}
    private fun openSheet(title:String,subtitle:String,primary:String?=null,onPrimary:(()->Unit)?=null,content:(LinearLayout)->Unit){
        closeSheet();stopMini();hideSaver()
        val v=FrameLayout(this).apply{setBackgroundColor(Color.rgb(5,7,10));elevation=35f;isClickable=true}
        val col=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dpi(16),dpi(10),dpi(16),dpi(8))}
        val bar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;minimumHeight=dpi(44)}
        bar.addView(FrameLayout(this).apply{
            background=roundRect(uiPanel,9,uiStroke);contentDescription="Fechar";isClickable=true;isFocusable=true;setOnClickListener{closeSheet()}
            addView(ImageView(this@MainActivity).apply{setImageResource(R.drawable.ic_dd_close);imageTintList=android.content.res.ColorStateList.valueOf(Color.rgb(201,210,221))},FrameLayout.LayoutParams(dpi(17),dpi(17),Gravity.CENTER))
        },LinearLayout.LayoutParams(dpi(42),dpi(38)))
        val titles=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dpi(12),0,dpi(8),0)}
        titles.addView(uiText(title,17f,uiFg,true))
        titles.addView(uiText(subtitle,11.5f,uiMuted).apply{setPadding(0,dpi(3),0,0)})
        bar.addView(titles,LinearLayout.LayoutParams(0,-2,1f))
        if(primary!=null && onPrimary!=null)bar.addView(uiText(primary,13.5f,Color.rgb(12,20,33),true).apply{
            gravity=Gravity.CENTER;background=roundRect(uiAccent(),9);setPadding(dpi(20),dpi(11),dpi(20),dpi(11));isClickable=true;isFocusable=true;setOnClickListener{onPrimary()}
        })
        col.addView(bar,LinearLayout.LayoutParams(-1,-2))
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,0,0,dpi(12))}
        content(body)
        col.addView(ScrollView(this).apply{isScrollbarFadingEnabled=false;addView(body,FrameLayout.LayoutParams(-1,-2))},LinearLayout.LayoutParams(-1,0,1f).apply{topMargin=dpi(10)})
        v.addView(col,FrameLayout.LayoutParams(-1,-1))
        root.addView(v,FrameLayout.LayoutParams(-1,-1));sheet=v
    }
    private data class Tile(val title:String,val detail:String,val action:()->Unit)
    private fun menuSheet(title:String,subtitle:String,tiles:List<Tile>){
        openSheet(title,subtitle){body->
            tiles.chunked(3).forEach{group->
                val r=LinearLayout(this)
                group.forEach{t->
                    val card=LinearLayout(this).apply{
                        orientation=LinearLayout.VERTICAL;background=roundRect(uiPanel,12,uiStroke);setPadding(dpi(14),dpi(12),dpi(14),dpi(12));minimumHeight=dpi(70)
                        isClickable=true;isFocusable=true;contentDescription=t.title;setOnClickListener{t.action()}
                    }
                    card.addView(uiText(t.title,14.5f,uiFg,true))
                    card.addView(uiText(t.detail,11.5f,uiMuted).apply{maxLines=2;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding(0,dpi(5),0,0)})
                    r.addView(card,LinearLayout.LayoutParams(0,-1,1f).apply{marginEnd=dpi(8)})
                }
                repeat(3-group.size){r.addView(View(this),LinearLayout.LayoutParams(0,1,1f).apply{marginEnd=dpi(8)})}
                body.addView(r,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dpi(8)})
            }
        }
    }
    private inner class SettingsForm(val body: LinearLayout) {
        val writers = mutableListOf<(SharedPreferences.Editor) -> Unit>()
        private fun row(title: String, control: View) {
            if (body.childCount > 0) body.addView(View(this@MainActivity).apply { setBackgroundColor(uiStroke) }, LinearLayout.LayoutParams(-1, 1))
            val r = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dpi(54); setPadding(0, dpi(6), 0, dpi(6)) }
            r.addView(uiText(title, 14f, uiFg).apply { setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dpi(14) })
            r.addView(control)
            body.addView(r)
        }
        fun check(title: String, key: String, default: Boolean) {
            val accent = uiAccent()
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            val sw = Switch(this@MainActivity).apply {
                isChecked = prefs.getBoolean(key, default); contentDescription = title
                thumbTintList = android.content.res.ColorStateList(states, intArrayOf(accent, Color.rgb(154,166,180)))
                trackTintList = android.content.res.ColorStateList(states, intArrayOf(Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.rgb(42,52,66)))
            }
            row(title, sw); writers.add { it.putBoolean(key, sw.isChecked) }
        }
        fun number(title: String, key: String, default: Int, min: Int, max: Int) {
            var value = prefs.getInt(key, default).coerceIn(min, max)
            val step = if (max - min >= 200) 10 else if (max - min >= 60) 5 else 1
            val shown = uiText(value.toString(), 15f, uiFg, true).apply { gravity = Gravity.CENTER }
            fun button(label: String, delta: Int) = uiText(label, 18f, uiFg).apply {
                gravity = Gravity.CENTER; background = roundRect(uiPanel, 9, uiStroke); isClickable = true; isFocusable = true
                contentDescription = (if (delta > 0) "Aumentar " else "Diminuir ") + title
                setOnClickListener { value = (value + delta).coerceIn(min, max); shown.text = value.toString() }
                setOnLongClickListener { value = (value + delta * 5).coerceIn(min, max); shown.text = value.toString(); true }
            }
            val box = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL }
            box.addView(button("−", -step), LinearLayout.LayoutParams(dpi(42), dpi(38)))
            box.addView(shown, LinearLayout.LayoutParams(dpi(62), -2))
            box.addView(button("+", step), LinearLayout.LayoutParams(dpi(42), dpi(38)))
            row(title + "  ·  " + min + "–" + max, box); writers.add { it.putInt(key, value) }
        }
        fun choice(title: String, key: String, options: Array<String>) {
            var selected = prefs.getInt(key, 0).coerceIn(options.indices)
            val box = LinearLayout(this@MainActivity).apply { background = roundRect(uiPanel, 9, uiStroke); setPadding(dpi(3), dpi(3), dpi(3), dpi(3)) }
            val views = mutableListOf<TextView>()
            fun paint() = views.forEachIndexed { i, v -> v.background = if (i == selected) roundRect(Color.rgb(30,42,58), 6) else null; v.setTextColor(if (i == selected) uiFg else uiMuted) }
            options.forEachIndexed { i, o ->
                val v = uiText(o, 12.5f, uiMuted).apply { gravity = Gravity.CENTER; setPadding(dpi(10), dpi(8), dpi(10), dpi(8)); isClickable = true; setOnClickListener { selected = i; paint() } }
                views.add(v); box.addView(v)
            }
            paint()
            row(title, HorizontalScrollView(this@MainActivity).apply { isHorizontalScrollBarEnabled = false; addView(box) })
            writers.add { it.putInt(key, selected) }
        }
    }
    private fun form(title: String, build: SettingsForm.() -> Unit) {
        lateinit var builder: SettingsForm
        openSheet(title, "As alterações valem ao tocar em Salvar", "Salvar", {
            val edit = prefs.edit(); builder.writers.forEach { it(edit) }; edit.apply()
            closeSheet(); applySettings(); Toast.makeText(this, "Configurações salvas", Toast.LENGTH_SHORT).show()
        }) { body ->
            val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = roundRect(uiPanel, 12, uiStroke); setPadding(dpi(16), dpi(4), dpi(16), dpi(4)) }
            builder = SettingsForm(card).apply(build)
            body.addView(card, LinearLayout.LayoutParams(-1, -2))
        }
    }
    // ===== backup completo =====
    private fun applyBundle(b:com.deskdock.app.data.BackupBundle.Bundle):String=try{
        com.deskdock.app.data.BackupBundle.apply(applicationContext,b)
        applySettings();refreshTasks();refreshProductivity();refreshWater();controller.refreshCalendar();syncReminder()
        Toast.makeText(this,"Backup restaurado",Toast.LENGTH_SHORT).show();"applied"
    }catch(e:Exception){HealthMonitor.record(this,"Backup",e);Toast.makeText(this,"Falha ao restaurar o backup",Toast.LENGTH_LONG).show();"failed"}
    private fun restoreFromWeb(b:com.deskdock.app.data.BackupBundle.Bundle,complete:(String)->Unit):Boolean{
        if(!localPending.compareAndSet(false,true))return false
        runOnUiThread{
            if(uiScope==null || isFinishing){localPending.set(false);complete("rejected");return@runOnUiThread}
            var outcome="rejected"
            val d=AlertDialog.Builder(this).setTitle("Restaurar backup enviado pelo PC?")
                .setMessage("Será substituído: "+b.summary()+".\n\nCâmeras, senha de acesso e permissões não são alteradas.")
                .setPositiveButton("Restaurar"){_,_->outcome=applyBundle(b)}.setNegativeButton("Rejeitar",null).create()
            d.setOnDismissListener{localPending.set(false);complete(outcome);if(approvalDialog===d)approvalDialog=null}
            approvalDialog=d;d.show()
            uiScope?.launch{delay(120_000L);if(approvalDialog===d && d.isShowing)d.dismiss()}
        }
        return true
    }
    private fun configureLight(){
        sensors?.unregisterListener(lightListener);lux=null;brightnessSmoothed=null
        if(settings.adaptiveBrightness && uiScope!=null)sensors?.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT)?.let{sensors?.registerListener(lightListener,it,android.hardware.SensorManager.SENSOR_DELAY_NORMAL)}
    }
    private fun refreshWater(){dashboard.updateWater(waterStore.status(settings.waterGoal))}
    private fun addWater(ml:Int){runCatching{waterStore.add(ml,settings.waterGoal);refreshWater()}.onFailure{Toast.makeText(this,"Não foi possível registrar",Toast.LENGTH_SHORT).show()}}
    private fun waterMenu(){
        val w=waterStore.status(settings.waterGoal)
        val content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(24,8,24,8)}
        content.addView(TextView(this).apply{text="Hoje: "+w.today+" / "+w.goal+" ml\n\nÚltimos sete dias\n"+w.days.joinToString("\n"){it.first+" · "+it.second+" ml"};textSize=17f})
        val volume=EditText(this).apply{hint="Volume personalizado (ml)";inputType=InputType.TYPE_CLASS_NUMBER}
        content.addView(volume)
        val dialog=AlertDialog.Builder(this).setTitle("Hidratação").setView(ScrollView(this).apply{addView(content)}).setPositiveButton("Registrar",null).setNeutralButton("Configurar"){_,_->form("Hidratação"){check("Mostrar no painel de produtividade","module_hydration",true);number("Meta pessoal (ml)","water_goal",2000,250,6000);check("Lembretes durante expediente","water_reminders",false);number("Intervalo (min)","water_interval",60,15,240)}}.setNegativeButton("Fechar",null).create()
        val row=LinearLayout(this)
        listOf(200,300,500).forEach{ml->row.addView(Button(this).apply{text="+$ml";setOnClickListener{addWater(ml);dialog.dismiss();waterMenu()}},LinearLayout.LayoutParams(0,-2,1f))};content.addView(row)
        content.addView(Button(this).apply{text="Zerar registro de hoje";setOnClickListener{AlertDialog.Builder(this@MainActivity).setMessage("Zerar apenas o total de hoje?").setPositiveButton("Zerar"){_,_->waterStore.reset(settings.waterGoal);refreshWater();dialog.dismiss()}.setNegativeButton("Cancelar",null).show()}})
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{val ml=volume.text.toString().toIntOrNull();if(ml==null || ml !in 1..2000){volume.error="Informe 1 a 2000 ml"}else{addWater(ml);dialog.dismiss();waterMenu()}}};dialog.show()
    }
    private fun checkWaterReminder(){
        val now=System.currentTimeMillis()
        if(!settings.hydration || !settings.waterReminders || !settings.working(ZonedDateTime.now())){waterWorkSince=0;return}
        if(waterWorkSince==0L)waterWorkSince=now
        val w=waterStore.status(settings.waterGoal);if(w.today>=w.goal)return
        val state=controller.state.value
        if(alertOverlay!=null || morningOverlay!=null || ProductivityLogic.meetingPriority(state.events,now,state.calendar.error==null && state.agendaDate==LocalDate.now().toString()))return
        if(now-maxOf(waterWorkSince,w.lastAt,waterReminderAt)>=settings.waterInterval*60_000L){waterReminderAt=now;DockAutomation.notify(this,63,"Hidratação","Registre sua próxima pausa para beber água. "+w.today+" / "+w.goal+" ml.")}
    }
    private fun videoAllowed():Boolean{
        if(power.stage<2)return true
        Toast.makeText(this,"Vídeo pausado pela proteção térmica. Aguarde a temperatura baixar.",Toast.LENGTH_LONG).show();return false
    }
    private fun applyEnergy(next:com.deskdock.app.data.EnergyStatus){
        val old=power;power=next;dashboard.updateEnergy(next)
        if(old.sample?.plugged!=null && next.sample?.plugged!=null && old.sample.plugged!=next.sample.plugged && next.sample.at-old.sample.at in 1..90_000L){
            DockAutomation.notify(this,64,if(next.sample.plugged==true)"Alimentação restabelecida" else "Alimentação desconectada",if(next.sample.plugged==true)"O aparelho voltou a receber energia." else "O DeskDock está funcionando pela bateria.")
        }
        if(old.stage!=next.stage){
            if(next.stage>=1)stopMini()
            if(next.stage>=2){if(camera.isOpen())camera.stopSession();closeMosaic();radarDialog?.dismiss();radarDialog=null}
            if(next.stage>old.stage && next.stage>=2)DockAutomation.notify(this,65,"Proteção térmica · nível "+next.stage,"Bateria a "+next.sample?.temperature+" °C. Vídeo e consultas não essenciais pausados; verifique ventilação e carregador.")
            if(next.stage<2 && old.stage>=2){controller.refreshAll();information.refreshAll()}
            if(next.stage==0)syncMini()
        }
        brightness(System.currentTimeMillis())
    }
    private fun energyMenu(){
        val s=power.sample
        val message=buildString{
            append("Bateria: "+(s?.percent?.let{"$it%"} ?: "—")+"\nTemperatura: "+(s?.temperature?.let{"$it °C"} ?: "—")+"\nAlimentação: "+when(s?.plugged){true->"Conectada";false->"Desconectada";null->"Desconhecida"})
            append("\nCorrente: "+(s?.currentMa?.let{"$it mA"} ?: "Não informada")+"\nTensão: "+(s?.voltageMv?.let{"$it mV"} ?: "Não informada"))
            append("\nProteção: nível "+power.stage+"\nAutonomia: "+(power.minutes?.let{"aprox. "+(it/60)+"h "+(it%60)+"min"} ?: if(s?.plugged==true)"Conectado à energia" else "Aguardando dados de descarga"))
            append("\nSensor de luz: "+(if(sensors?.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT)==null)"Indisponível" else lux?.let{String.format("%.0f lux",it)} ?: "Disponível"))
            append("\n\nA proteção reduz consumo; não interrompe fisicamente o carregamento.")
        }
        AlertDialog.Builder(this).setTitle("Energia e bateria").setMessage(message).setPositiveButton("Configurar"){_,_->form("Energia"){check("Proteção térmica automática","thermal_protection",true);check("Brilho adaptativo (sensor de luz)","adaptive_brightness",false);number("Brilho mínimo (%)","brightness_min",10,1,100);number("Brilho máximo (%)","brightness_max",65,1,100)}}.setNeutralButton("Histórico"){_,_->energyHistory()}.setNegativeButton("Fechar",null).show()
    }
    private fun energyHistory(){
        uiScope?.launch{
            val (history,events)=withContext(Dispatchers.IO){energyStore.history(100) to energyStore.events()}
            val fmt=DateTimeFormatter.ofPattern("dd/MM HH:mm")
            fun stamp(at:Long)=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(fmt)
            val message="Interrupções observadas\n"+events.take(20).joinToString("\n"){stamp(it.at)+" · "+if(it.plugged)"Energia restabelecida" else "Alimentação desconectada"}+"\n\nÚltimas amostras\n"+history.joinToString("\n"){stamp(it.at)+" · "+(it.percent ?: "—")+"% · "+(it.temperature ?: "—")+" °C"}
            AlertDialog.Builder(this@MainActivity).setTitle("Histórico de energia").setMessage(message).setPositiveButton("Fechar",null).show()
        }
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
        val message = LocalServerService.diagnostic()+"\n\n"+"Abertura automática: "+(if(Build.VERSION.SDK_INT<29 || Settings.canDrawOverlays(this))"autorizada" else "notificação")+"\nAlarmes exatos: "+(if(DockAutomation.exactAllowed(this))"permitidos" else "aproximados")+"\nAdministrador: "+(if(DockAutomation.adminEnabled(this))"ativo" else "inativo")+"\n\nInternet: " + (if(connected) "conectada" else "sem conexão validada") + "\n\nAgenda: " + format(s.calendar) + "\n" + s.calendarSource +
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
        if(requestCode == 42){controller.refreshAll();information.refreshNetwork()}
    }
    private fun enterImmersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
}
