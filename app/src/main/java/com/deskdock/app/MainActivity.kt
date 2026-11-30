package com.deskdock.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settings = DockSettings.read(prefs)
        controller = DashboardController(applicationContext)
        dashboard = DockView(this).apply {
            onRefreshRequested = { controller.refreshAll() }
            onSettingsRequested = { settingsMenu() }
            onCameraRequested = { openCamera() }
            onDiagnosticsRequested = { diagnostics() }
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
    override fun onResume() {
        super.onResume()
        enterImmersive()
        settings = DockSettings.read(prefs)
        controller.start()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        uiScope = s
        s.launch { controller.state.collect { state -> dashboard.render(state,settings); brightness(state.now) } }
        s.launch { while(isActive) { delay(90_000L); dashboard.shiftForBurnInProtection(settings.shift) } }
        restartForecast()
    }
    override fun onPause() {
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
        val hour = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour
        val value = (if(Agenda.workTime(hour,settings.start,settings.end)) settings.dayBrightness else settings.nightBrightness)/100f
        if (value != lastBrightness) { lastBrightness = value; window.attributes = window.attributes.apply { screenBrightness = value } }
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
        brightness(System.currentTimeMillis()); restartForecast()
    }
    private fun openCamera() {
        val url = prefs.getString("camera_rtsp_url",null).orEmpty().trim()
        if (url.isBlank()) { cameraConfig(); return }
        if (!url.startsWith("rtsp://",true)) { cameraConfig(); return }
        camera.open(url,settings.cameraSeconds)
    }
    private fun cameraConfig() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(prefs.getString("camera_rtsp_url","")); hint = "rtsp://…"
        }
        val dialog = AlertDialog.Builder(this).setTitle("Endereço RTSP")
            .setMessage("O endereço e suas credenciais ficam neste aparelho.")
            .setView(input).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val url = input.text.toString().trim()
            if(url.isNotEmpty() && !url.startsWith("rtsp://",true)) input.error = "Informe uma URL RTSP"
            else { camera.stopSession(); prefs.edit().putString("camera_rtsp_url",url).apply(); dialog.dismiss() }
        } }
        dialog.show()
    }
    private fun settingsMenu() {
        val categories = arrayOf("Módulos do painel","Aparência e horário","Agenda e clima","Câmera RTSP","Diagnóstico e permissões","Posição e tamanho dos módulos")
        AlertDialog.Builder(this).setTitle("Configurações · DeskDock")
            .setItems(categories) { _, which -> when(which) {
                0 -> form(categories[0]) { check("Clima","module_weather",true); check("Agenda","module_agenda",true); check("Bateria","module_battery",true); check("Câmera","module_camera",true) }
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
                    check("Qualidade do ar","show_air",true)
                    check("Índice UV","show_uv",true)
                    check("Nascer e pôr do sol","show_sun",true)
                    check("Alternar previsões automaticamente","forecast_alternate",false)
                    number("Previsão horária (segundos)","hourly_seconds",60,10,300)
                    number("Previsão diária (segundos)","daily_seconds",30,10,300)
                }
                3 -> AlertDialog.Builder(this).setTitle("Câmera RTSP").setItems(arrayOf("Endereço da câmera","Tempo de exibição")) { _, item ->
                    if(item == 0) cameraConfig() else form("Tempo de exibição") { number("Retorno ao painel (segundos)","camera_seconds",30,10,300) }
                }.setNegativeButton("Fechar",null).show()
                4 -> diagnostics()
                5 -> layoutSettings()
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
        val message = "Internet: " + (if(connected) "conectada" else "sem conexão validada") + "\n\nAgenda: " + format(s.calendar) + "\n" + s.calendarSource +
            "\n\nClima: " + format(s.weatherStatus) + "\n" + s.location +
            "\n\nBateria: " + format(s.batteryStatus) + "\nCâmera: " + format(s.cameraStatus) +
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
