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
import com.deskdock.app.data.LocalConfigServer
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
    private var boundIp:String?=null
    private var dayKey=""
    private var pageIndex=0
    private val defaultZones=ProductivityLogic.DEFAULT_ZONES
    private var lastBrightness = -1f
    private var radarDialog:android.app.Dialog?=null
    private val cameraStore by lazy{CameraStore(prefs)}
    private var localServer:LocalConfigServer?=null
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
        settings = effectiveSettings()
        if(intent.getBooleanExtra("scheduled_launch",false) && Build.VERSION.SDK_INT>=27) setTurnScreenOn(true)
        if(HealthMonitor.safeMode(this)) HealthMonitor.setSafe(this,true)
        controller = DashboardController(applicationContext)
        information=InformationController(applicationContext)
        dashboard = DockView(this).apply {
            onRefreshRequested = { controller.refreshAll(); information.refreshAll() }
            onSettingsRequested = { settingsMenu() }
            onCameraRequested = { openCamera() }
            onDiagnosticsRequested = { diagnostics() }
            onRadarRequested = { showRadar() }
            onTimerRequested = { timerMenu() }
            onHolidaysRequested = { holidayCalendar() }
            onWeekRequested={weeklyAgenda()};onTasksRequested={taskMenu()};onSkipRequested={event->confirmSkip(event)};onWorldRequested={worldSettings()};onNotesRequested={notesMenu()};onNetworkRequested={networkHistory()};onRssRequested={rssSettings()};onFootballRequested={footballSettings()};onPageRequested={pageMenu()};onPageSelected={index->pageIndex=index;dashboard.setPage(index);restartRotation(false);syncMini()}
        }
        camera = CameraSession(this) { controller.camera(it) }
        camera.onNotice={Toast.makeText(this,it,Toast.LENGTH_SHORT).show()};camera.onSnapshot={saveSnapshot(it)}
        root = FrameLayout(this).apply {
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
    private fun effectiveSettings():DockSettings {
        val s=DockSettings.read(prefs).forDate(ZonedDateTime.now())
        return if(HealthMonitor.safeMode(this))s.copy(weather=false,agenda=false,camera=false,fx=false,radar=false,rest=false,sleep=false,wake=false,forceLock=false,animations=false,alternate=false,rotate=false,world=false,notes=false,network=false,wifi=false,rss=false,football=false,tasks=false,week=false,saver=false) else s
    }
    override fun onResume() {
        super.onResume()
        enterImmersive()
        settings = effectiveSettings()
        controller.start()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler{_,e->HealthMonitor.record(this,"Interface",e)})
        uiScope = s
        lastInput=android.os.SystemClock.elapsedRealtime();dayKey=LocalDate.now().toString()
        ensureLocalServer()
        s.launch{while(isActive){delay(5_000L);runCatching{ensureLocalServer();refreshTasks();updateSaver();val today=LocalDate.now().toString();if(today!=dayKey){dayKey=today;applySettings()}}.onFailure{HealthMonitor.record(this@MainActivity,"Rotina",it)}}}
        information.start()
        s.launch{information.state.collect{value->dashboard.updateInformation(value)}}
        refreshProductivity()
        s.launch{while(isActive){runCatching{notesStore.deliverDue();refreshProductivity()}.onFailure{HealthMonitor.record(this@MainActivity,"Lembretes",it)};delay(30_000L)}}
        s.launch { controller.state.collect { state ->
            runCatching{dashboard.render(state,settings);syncMini()}.onFailure{HealthMonitor.record(this@MainActivity,"Renderização",it)}
            runCatching{brightness(state.now)}.onFailure{HealthMonitor.record(this@MainActivity,"Energia",it)}
            runCatching{checkAlerts(state)}.onFailure{HealthMonitor.record(this@MainActivity,"Alertas",it)}
        } }
        s.launch { while(isActive){runCatching{sampler.sample()}.onSuccess{metrics=it};delay(30_000L)} }
        s.launch { while(isActive) { updateTimer(); delay(if(prefs.getLong("timer_end",0)>0) 1000L else 5000L) } }
        DockAutomation.scheduleWake(this)
        val timerEnd=prefs.getLong("timer_end",0); if(timerEnd>System.currentTimeMillis()) DockAutomation.scheduleTimer(this,timerEnd) else DockAutomation.finishTimer(this)
        s.launch { while(isActive) { delay(90_000L); dashboard.shiftForBurnInProtection(settings.shift) } }
        restartForecast();restartRotation()
    }
    override fun onPause() {
        hideSaver();closeLocalConfig(); radarDialog?.dismiss(); radarDialog=null
        uiScope?.cancel(); uiScope = null;
        stopMini();closeMosaic();camera.stopSession(); forecastJob = null;rotationJob=null
        information.stop()
        controller.stop()
        super.onPause()
    }
    override fun onDestroy() {
        stopMini();closeMosaic();camera.dispose();pendingSnapshot?.recycle();pendingSnapshot=null;super.onDestroy()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if(hasFocus) enterImmersive();if(::dashboard.isInitialized && ::camera.isInitialized)syncMini() }
    @Deprecated("Legacy back handling for Android 8 compatibility")
    override fun onBackPressed() { if(camera.isOpen()) camera.stopSession() else if(mosaic!=null)closeMosaic() else super.onBackPressed() }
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
        val value = if(saverView!=null) .08f else if(sleeping) -1f else (if(working) settings.dayBrightness else settings.nightBrightness)/100f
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
        settings = effectiveSettings()
        dashboard.render(controller.state.value,settings,true);syncMini()
        if(!settings.shift) dashboard.shiftForBurnInProtection(false)
        brightness(System.currentTimeMillis()); restartForecast();restartRotation(); DockAutomation.scheduleWake(this)
        refreshProductivity();refreshTasks();hideSaver();information.configChanged();controller.refreshAll();ensureLocalServer()
    }
    private fun loadCameras():List<CameraConfig>?=try{cameraStore.load()}catch(e:Exception){HealthMonitor.record(this,"Cofre de câmeras",e);Toast.makeText(this,"Não foi possível acessar as câmeras. Dados preservados.",Toast.LENGTH_LONG).show();null}
    private fun saveCameras(list:List<CameraConfig>):Boolean=try{cameraStore.save(list);true}catch(e:Exception){HealthMonitor.record(this,"Cofre de câmeras",e);Toast.makeText(this,"Não foi possível salvar as câmeras",Toast.LENGTH_LONG).show();false}
    private fun stopMini(){
        val old=mini;mini=null;miniAddress=null
        old?.dispose();dashboard.cameraPreviewHost.removeAllViews()
    }
    private fun syncMini(){
        val host=dashboard.cameraPreviewHost
        if(uiScope==null || saverView!=null || !settings.camera || !settings.cameraMini || host.visibility!=View.VISIBLE || camera.isOpen() || mosaic!=null || cameraDialogOpen || radarDialog!=null || !hasWindowFocus()){
            if(mini!=null)stopMini();return
        }
        val config=runCatching{cameraStore.load().firstOrNull()}.getOrNull()
        if(config==null){
            if(host.childCount==0)host.addView(TextView(this).apply{text="Cadastrar câmera";gravity=Gravity.CENTER;setTextColor(Color.WHITE);setOnClickListener{editCamera(null)}},FrameLayout.LayoutParams(-1,-1))
            return
        }
        val address=config.url
        if(mini!=null && miniAddress==address)return
        stopMini()
        val player=CameraSession(this,true){_ -> }
        mini=player;miniAddress=address
        player.onExpand={openFull(config)}
        host.addView(player,FrameLayout.LayoutParams(-1,-1))
        host.addView(TextView(this).apply{text=config.name+" · ampliar";setTextColor(Color.WHITE);setBackgroundColor(Color.argb(180,15,20,30));setPadding(8,6,8,6);setOnClickListener{openFull(config)}},FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM))
        player.open(address,settings.cameraSeconds,test=true)
    }
    private fun openFull(config:CameraConfig){
        closeMosaic();stopMini()
        camera.open(config.url,settings.cameraSeconds,onClosed={if(uiScope!=null)dashboard.post{syncMini()}})
    }
    private fun closeMosaic(){
        val old=mosaic ?: return
        mosaic=null;mosaicPlayers.forEach{it.dispose()};mosaicPlayers.clear();root.removeView(old)
    }
    private fun showMosaic(configs:List<CameraConfig>){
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
        radarDialog?.dismiss()
        stopMini()
        val dialog=android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(Color.rgb(10,14,20))}
        val toolbar=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;setPadding(8,0,8,0)}
        val caption=TextView(this).apply{setTextColor(Color.WHITE);textSize=12f;gravity=Gravity.CENTER_VERTICAL;text="Radar · carregando…";maxLines=2}
        toolbar.addView(caption,LinearLayout.LayoutParams(0,-2,1f))
        val image=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;setBackgroundColor(Color.BLACK);contentDescription="Mapa de chuva de Pirituba ou Grande São Paulo"}
        val credit=TextView(this).apply{setTextColor(Color.LTGRAY);textSize=10f;text="Weather data by RainViewer · © OpenStreetMap contributors";gravity=Gravity.CENTER;setPadding(4,3,4,3);setOnClickListener{runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.rainviewer.com/")))}}}
        body.addView(toolbar,LinearLayout.LayoutParams(-1,-2))
        body.addView(image,LinearLayout.LayoutParams(-1,0,1f))
        body.addView(credit,LinearLayout.LayoutParams(-1,-2))
        dialog.setContentView(body)
        var job:Job?=null;var animation:Job?=null;var frames:List<RadarRepository.Frame> = emptyList();var zoom=RadarViewport.LOCAL;var generation=0;var animated=false;var cursor=0
        fun showFrame(){
            val frame=frames.getOrNull(cursor) ?: return
            image.setImageBitmap(frame.bitmap)
            val stamp=Instant.ofEpochMilli(frame.time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))
            caption.text=(if(zoom==RadarViewport.LOCAL)"Pirituba" else "Grande SP")+" · "+stamp+" · "+(cursor+1)+"/"+frames.size+" · observado"
        }
        fun play(){
            animation?.cancel();animation=null
            if(animated && frames.size>1)animation=scope.launch{while(isActive){showFrame();delay(if(cursor==frames.lastIndex)1200L else 650L);cursor=(cursor+1)%frames.size}}
        }
        fun fetch(){
            if(image.width<=0 || image.height<=0)return
            val request=++generation;val requestedZoom=zoom;val aspect=image.width.toDouble()/image.height
            job?.cancel();animation?.cancel();caption.text="Radar · carregando…"
            val wantsAnimation=animated
            job=scope.launch{
                var fresh:List<RadarRepository.Frame> = emptyList()
                try{
                    val loaded=withContext(Dispatchers.IO){val value=RadarRepository(applicationContext).frames(requestedZoom,aspect,wantsAnimation);fresh=value;value}
                    if(!dialog.isShowing || request!=generation)return@launch
                    image.setImageDrawable(null);frames.forEach{it.bitmap.recycle()};frames=loaded;fresh=emptyList()
                    cursor=if(animated)0 else frames.lastIndex;showFrame();play()
                }catch(e:CancellationException){throw e}catch(e:Exception){if(request==generation){HealthMonitor.record(this@MainActivity,"Radar",e);caption.text=if(frames.isEmpty())"Radar indisponível" else "Falha ao atualizar · mapa anterior"}}
                finally{fresh.forEach{it.bitmap.recycle()}}
            }
        }
        fun control(title:String,action:()->Unit){
            toolbar.addView(Button(this).apply{text=title;isAllCaps=false;textSize=11f;minHeight=0;minimumHeight=0;setPadding(12,5,12,5);setOnClickListener{action()}},LinearLayout.LayoutParams(-2,-2))
        }
        control("Pirituba"){zoom=RadarViewport.LOCAL;fetch()}
        control("Grande SP"){zoom=RadarViewport.REGION;fetch()}
        control("Animar / pausar"){animated=!animated;if(animated && frames.size<=1)fetch() else play()}
        control("Atualizar"){fetch()}
        control("Fechar"){dialog.dismiss()}
        dialog.setOnDismissListener{generation++;job?.cancel();animation?.cancel();image.setImageDrawable(null);frames.forEach{it.bitmap.recycle()};frames=emptyList();if(radarDialog===dialog)radarDialog=null;dashboard.post{syncMini()}}
        radarDialog=dialog
        dialog.show()
        dialog.window?.apply{
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
            setLayout(-1,-1)
            decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        image.addOnLayoutChangeListener{_,l,t,r,b,ol,ot,or,ob->if(r-l>0 && b-t>0 && (r-l!=or-ol || b-t!=ob-ot))fetch()}
        image.post{if(job==null && dialog.isShowing)fetch()}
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
        val categories = arrayOf("Módulos do painel","Aparência e horário","Agenda e clima","Câmeras RTSP","Diagnóstico e permissões","Organizar painéis (prévia)","Automação e energia","Feriados","Permissões de automação","Configurar pelo computador","Backup e atualização","Estabilidade e recuperação","Dashboards e produtividade","Informações e rede")
        AlertDialog.Builder(this).setTitle("Configurações · DeskDock")
            .setItems(categories) { _, which -> when(which) {
                0 -> form(categories[0]) { check("Clima","module_weather",true); check("Agenda","module_agenda",true); check("Bateria","module_battery",true); check("Câmera","module_camera",true); check("Dólar","module_fx",true); check("Temporizador","module_timer",true); check("Radar de chuva","module_radar",true); check("Feriados","show_holidays",true);check("Relógios internacionais","module_world",true);check("Anotações","module_notes",true);check("Expediente","module_work",true);check("Internet","module_network",true);check("Wi-Fi","module_wifi",true);check("Notícias RSS","module_rss",ProductivityLogic.DEFAULT_INFO);check("Futebol","module_football",ProductivityLogic.DEFAULT_INFO);check("Tarefas","module_tasks",true);check("Agenda semanal","module_week",true) }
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
            } }.setNegativeButton("Fechar",null).show()
    }
    private fun availablePages():List<Int>{
        val active=buildSet{add(DockModule.CLOCK);if(settings.world)add(DockModule.WORLD);if(settings.notes)add(DockModule.NOTES);if(settings.timer)add(DockModule.TIMER);if(settings.workProgress)add(DockModule.WORK);if(settings.tasks)add(DockModule.TASKS);if(settings.week)add(DockModule.WEEK);if(settings.network || settings.wifi)add(DockModule.NETWORK);if(settings.rss)add(DockModule.RSS);if(settings.football)add(DockModule.FOOTBALL)}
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
                delay(settings.rotateSeconds*1000L)
                if(!hasWindowFocus() || camera.isOpen() || mosaic!=null || radarDialog?.isShowing==true || saverView!=null)continue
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
        AlertDialog.Builder(this).setTitle("Dashboards e produtividade").setItems(arrayOf("Rotação automática","Relógios internacionais","Anotações e lembretes","Indicador de expediente","Habilitar painéis","Agenda semanal / ignoradas","Quadro de tarefas","Modo fim de semana","Protetor de tela")){_,i->when(i){
            0 -> form("Rotação automática"){check("Alternar dashboards automaticamente","rotate_pages",false);number("Intervalo (segundos)","rotate_seconds",30,10,300)}
            1 -> worldSettings()
            2 -> notesMenu()
            5 -> weeklyAgenda()
            6 -> taskMenu()
            7 -> form("Modo fim de semana"){check("Ativar no sábado e domingo","weekend_mode",false);DockModule.entries.filter{it!=DockModule.CLOCK}.forEach{check(it.title,"weekend_"+it.name,it in DockSettings().weekendModules)}}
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
        val text=EditText(this).apply{hint="Anotação";setText(old?.text.orEmpty());maxLines=5;filters=arrayOf(android.text.InputFilter.LengthFilter(500))}
        var due=old?.due ?: 0L
        val dueLabel=TextView(this)
        fun refreshDue(){dueLabel.text=if(due==0L)"Sem lembrete" else "Lembrete: "+Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))}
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
        val builder=AlertDialog.Builder(this).setTitle(if(old==null)"Nova anotação" else "Editar anotação").setView(ScrollView(this).apply{addView(body)}).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null)
        if(old!=null)builder.setNeutralButton("Excluir"){_,_->AlertDialog.Builder(this).setTitle("Excluir anotação?").setPositiveButton("Excluir"){_,_->notesStore.save(notesStore.load().filterNot{it.id==old.id});refreshProductivity()}.setNegativeButton("Cancelar",null).show()}
        val dialog=builder.create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val value=text.text.toString().trim()
            if(value.isEmpty()){text.error="Informe uma anotação";return@setOnClickListener}
            if(due>0 && due<=System.currentTimeMillis() && due!=old?.due){Toast.makeText(this,"Escolha um horário futuro",Toast.LENGTH_SHORT).show();return@setOnClickListener}
            try{
                val notes=notesStore.load().toMutableList()
                if(old==null)notes.add(notesStore.newNote(value,due))
                else{val i=notes.indexOfFirst{it.id==old.id};if(i>=0)notes[i]=old.copy(text=value,due=due,notified=if(due==old.due)old.notified else false)}
                notesStore.save(notes);refreshProductivity();dialog.dismiss();if(due>0)requestNotificationPermission()
            }catch(e:Exception){HealthMonitor.record(this,"Anotações",e);Toast.makeText(this,"Não foi possível salvar (máximo 50 anotações)",Toast.LENGTH_LONG).show()}
        }}
        dialog.show()
    }
    private fun infoMenu(){
        AlertDialog.Builder(this).setTitle("Informações e rede").setItems(arrayOf("Internet e Wi-Fi","Histórico de quedas","Fontes RSS","Futebol","Filtro de notícias")){_,i->when(i){
            0 -> form("Internet e Wi-Fi"){check("Medir conectividade e resposta HTTPS","module_network",true);check("Exibir intensidade Wi-Fi","module_wifi",true)}
            1 -> networkHistory()
            2 -> rssSettings()
            3 -> footballSettings()
            4 -> form("Filtro de notícias"){check("Ocultar notícias policiais e violentas","filter_news",true)}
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
    private fun closeLocalConfig(){
        localServer?.close();localServer=null;boundIp=null;localPending.set(false)
        approvalDialog?.dismiss();approvalDialog=null
        val d=localDialog;localDialog=null;d?.dismiss()
    }
    private fun ensureLocalServer(){
        if(uiScope==null || !localPassword.configured() || HealthMonitor.safeMode(this)){if(localServer!=null)closeLocalConfig();return}
        try{
            val cm=getSystemService(ConnectivityManager::class.java) ?: error("Rede indisponível")
            val net=cm.activeNetwork ?: error("Wi-Fi indisponível")
            check(cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true)
            val ip=cm.getLinkProperties(net)?.linkAddresses?.map{it.address}?.firstOrNull{it is Inet4Address && it.isSiteLocalAddress} ?: error("Wi-Fi sem IPv4 local")
            if(localServer?.isActive()==true && boundIp==ip.hostAddress)return
            closeLocalConfig()
            lateinit var server:LocalConfigServer
            server=LocalConfigServer(ip,prefs,localPassword,taskStore,{runOnUiThread{refreshTasks()}}){json->
                if(!localPending.compareAndSet(false,true))false
                else {
                    runOnUiThread{
                        if(localServer!==server || !server.isActive()){localPending.set(false);return@runOnUiThread}
                        val before=SettingsBackup.snapshot(prefs)
                        val changes=SettingsBackup.fields.filter{json.has(it.key) && json.get(it.key)!=before.opt(it.key)}
                            .map{it.label+": "+before.opt(it.key)+" → "+json.get(it.key)}.toMutableList()
                        if(json.optString("module_order")!=before.optString("module_order"))changes.add("Nova ordem dos módulos")
                        val d=AlertDialog.Builder(this).setTitle("Aprovar configuração do PC?")
                            .setMessage(if(changes.isEmpty())"Nenhuma alteração identificada." else changes.joinToString("\n"))
                            .setPositiveButton("Aplicar"){_,_->
                                if(localServer===server && server.isActive()){
                                    try{check(SettingsBackup.apply(prefs,json));applySettings();Toast.makeText(this,"Configurações aplicadas",Toast.LENGTH_SHORT).show()}
                                    catch(e:Exception){HealthMonitor.record(this,"Configuração local",e);Toast.makeText(this,"Falha ao aplicar",Toast.LENGTH_LONG).show()}
                                }
                            }.setNegativeButton("Rejeitar",null).create()
                        d.setOnDismissListener{localPending.set(false);if(approvalDialog===d)approvalDialog=null}
                        approvalDialog=d;d.show()
                    }
                    true
                }
            }
            localServer=server;boundIp=ip.hostAddress
        }catch(e:Exception){if(localServer!=null)closeLocalConfig()}
    }
    private fun openLocalConfig(){
        ensureLocalServer()
        val active=localPassword.configured()
        val d=AlertDialog.Builder(this).setTitle("Acesso pelo computador")
            .setMessage((localServer?.address ?: if(active)"Aguardando Wi-Fi" else "Cadastre uma senha para habilitar")+"\n\nAcesso automático enquanto o DeskDock estiver em primeiro plano. Tarefas sem confirmação no celular. Configurações gerais ainda exigem aprovação. HTTP não criptografado: use somente rede privada de confiança e uma senha exclusiva.")
            .setPositiveButton(if(active)"Trocar senha" else "Cadastrar senha"){_,_->passwordDialog()}
            .setNegativeButton("Fechar",null)
        if(active)d.setNeutralButton("Desativar"){_,_->AlertDialog.Builder(this).setTitle("Desativar acesso pelo PC?").setPositiveButton("Desativar"){_,_->closeLocalConfig();localPassword.clear()}.setNegativeButton("Cancelar",null).show()}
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
            try{localPassword.set(pass);closeLocalConfig();ensureLocalServer();d.dismiss();openLocalConfig()}catch(e:Exception){first.error="Não foi possível salvar a senha"}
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
        if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN){lastInput=android.os.SystemClock.elapsedRealtime();if(saverView!=null){hideSaver();return true}}
        return super.dispatchTouchEvent(event)
    }
    private fun hideSaver(){saverView?.let{root.removeView(it)};saverView=null;saverClock=null;if(::settings.isInitialized && ::root.isInitialized)brightness(System.currentTimeMillis())}
    private fun updateSaver(){
        val state=controller.state.value;val now=System.currentTimeMillis()
        val warning=settings.rainAlert && state.weather?.let{now-it.updatedAtMillis<45*60_000 && WeatherWarnings.upcoming(it.hourly,now).isNotEmpty()}==true
        val meeting=settings.agenda && state.calendar.error==null && state.agendaDate==LocalDate.now().toString() && ProductivityLogic.meetingPriority(state.events,now,state.calendar.updated!=null)
        val allowed=settings.saver && !camera.isOpen() && mosaic==null && radarDialog==null && hasWindowFocus() && !meeting && !warning && !settings.sleep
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
        val options=arrayOf("Exportar layout e preferências (sem câmeras)","Restaurar layout e preferências","Verificar atualização")
        AlertDialog.Builder(this).setTitle("Backup e atualização").setItems(options){_,i->
            when(i){
                0 -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"DeskDock-config.json"),61)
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
                contentResolver.openOutputStream(uri,"wt")?.use{it.write(SettingsBackup.encode(prefs).toByteArray(Charsets.UTF_8))} ?: error("Arquivo indisponível")
                Toast.makeText(this,"Backup salvo",Toast.LENGTH_SHORT).show()
            }catch(e:Exception){HealthMonitor.record(this,"Backup",e);Toast.makeText(this,"Falha ao exportar",Toast.LENGTH_LONG).show()}
        }else if(requestCode==62){
            try{
                val raw=contentResolver.openInputStream(uri)?.use{input->
                    val out=java.io.ByteArrayOutputStream();val b=ByteArray(4096)
                    while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<=65536);out.write(b,0,n)};out.toString("UTF-8")
                } ?: error("Arquivo indisponível")
                val json=SettingsBackup.decode(raw)
                AlertDialog.Builder(this).setTitle("Restaurar configurações?").setMessage("As configurações compatíveis serão substituídas. Câmeras e permissões permanecem como estão.")
                    .setPositiveButton("Restaurar"){_,_->try{check(SettingsBackup.apply(prefs,json));applySettings()}catch(e:Exception){HealthMonitor.record(this,"Backup",e);Toast.makeText(this,"Falha ao restaurar",Toast.LENGTH_LONG).show()}}.setNegativeButton("Cancelar",null).show()
            }catch(e:Exception){HealthMonitor.record(this,"Backup",e);Toast.makeText(this,"Backup inválido ou incompatível",Toast.LENGTH_LONG).show()}
        }
    }
    private fun checkUpdate(){
        if(updating)return
        val scope=uiScope ?: return
        updating=true
        Toast.makeText(this,"Verificando versões oficiais…",Toast.LENGTH_SHORT).show()
        scope.launch{
            try{
                val repo=UpdateRepository(applicationContext)
                val release=withContext(Dispatchers.IO){repo.latest()}
                if(release==null)AlertDialog.Builder(this@MainActivity).setTitle("Atualização").setMessage("Nenhuma versão mais recente com APK publicada no GitHub Releases.").setPositiveButton("Fechar",null).show()
                else AlertDialog.Builder(this@MainActivity).setTitle("Versão "+release.version+" disponível").setMessage("Baixar APK e verificar pacote, versão e assinatura antes de abrir o instalador do Android?")
                    .setPositiveButton("Baixar"){_,_->downloadUpdate(repo,release)}.setNegativeButton("Cancelar",null).show()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){HealthMonitor.record(this@MainActivity,"Atualização",e);Toast.makeText(this@MainActivity,"Não foi possível consultar atualizações",Toast.LENGTH_LONG).show()}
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
            catch(e:Exception){HealthMonitor.record(this@MainActivity,"Atualização",e);AlertDialog.Builder(this@MainActivity).setTitle("Atualização não instalada").setMessage("O download ou a verificação falhou. APKs com assinatura diferente não são instalados.").setPositiveButton("Fechar",null).show()}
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
            DockModule.WORK->saved.workProgress;DockModule.NETWORK->saved.network||saved.wifi;DockModule.RSS->saved.rss;DockModule.FOOTBALL->saved.football;DockModule.TASKS->saved.tasks;DockModule.WEEK->saved.week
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
        if(requestCode == 42){controller.refreshAll();information.refreshNetwork()}
    }
    private fun enterImmersive() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
}
