package com.deskdock.app.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import com.deskdock.app.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

class DashboardController(private val context: Context) {
    private val exchangeRepo=ExchangeRepository()
    private val preferences=context.getSharedPreferences("deskdock",Context.MODE_PRIVATE)
    private var exchangeJob:Job?=null
    private val nowcast=NowcastAlert()
    private var nowcastJob:Job?=null
    private val calendarRepo = CalendarRepository(context)
    private val weatherRepo = WeatherRepository()
    private val locationRepo = LocationRepository(context)
    private val cache = context.getSharedPreferences("deskdock_weather_cache", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(DashboardState())
    val state = mutable.asStateFlow()
    private var scope: CoroutineScope? = null
    private var calendarJob: Job? = null
    private var weatherJob: Job? = null
    private var calendarPending = false
    private var observing = false
    private var lastLocation: LocationRepository.Coordinates? = null
    private val handler = Handler(Looper.getMainLooper())
    private val changed = Runnable { refreshCalendar() }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            handler.removeCallbacks(changed); handler.postDelayed(changed, 350)
        }
    }
    init {
        runCatching {
            val forecast = JSONObject(cache.getString("forecast", null) ?: error("No cache"))
            val air = cache.getString("air", null)?.let { JSONObject(it) }
            val timestamp = cache.getLong("timestamp", 0)
            mutable.update { it.copy(weather = weatherRepo.parse(WeatherRepository.Payload(forecast, air), timestamp),
                weatherStatus = ServiceStatus(timestamp), location = cache.getString("location", "").orEmpty(),latitude=cache.getString("lat",null)?.toDoubleOrNull(),longitude=cache.getString("lon",null)?.toDoubleOrNull()) }
        }
    }
    private fun restoreQuote() {
        val bid=cache.getString("exchange_bid",null)?.toDoubleOrNull()
        val stamp=cache.getLong("exchange_stamp",0L)
        if(bid!=null && bid.isFinite() && bid>0 && stamp>0) mutable.update { it.copy(exchange=ExchangeQuote(bid,stamp),exchangeStatus=ServiceStatus(cache.getLong("exchange_updated",stamp))) }
    }
    fun start() {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _,e -> HealthMonitor.record(context,"Serviço",e) })
        scope = s
        observe()
        if(mutable.value.exchange==null) restoreQuote()
        s.launch { while(isActive) {
            if(!HealthMonitor.safeMode(context) && ThermalGate.stage<2 && DockSettings.read(preferences).forDate(java.time.ZonedDateTime.now()).fx) {
                val status=mutable.value.exchangeStatus
                if(status.updated==null || status.error!=null || System.currentTimeMillis()-status.updated>= (if(ThermalGate.stage==1)15 else 5)*60_000L) refreshExchange()
            }
            delay(60_000L)
        } }
        s.launch {
            while (isActive) {
                mutable.update { it.copy(now = System.currentTimeMillis()) }
                delay(60_000L - System.currentTimeMillis() % 60_000L)
            }
        }
        s.launch { while (isActive) { if(!HealthMonitor.safeMode(context) && (DockSettings.read(preferences).forDate(java.time.ZonedDateTime.now()).let{it.agenda||it.week})) refreshCalendar(); refreshBattery(); delay(if(ThermalGate.stage>=1)120_000L else 60_000L) } }
        s.launch { while (isActive) {
            val status = mutable.value.weatherStatus
            if (!HealthMonitor.safeMode(context) && DockSettings.read(preferences).forDate(java.time.ZonedDateTime.now()).weather && (status.error != null || status.updated == null || System.currentTimeMillis() - status.updated > (if(ThermalGate.stage==1)60 else 30) * 60_000L)) refreshWeather()
            delay(60_000L)
        } }
        s.launch { while (isActive) {
            val p = DockSettings.read(preferences).forDate(java.time.ZonedDateTime.now())
            if (!HealthMonitor.safeMode(context) && ThermalGate.stage < 2 && p.weather && p.nowcastAlert && System.currentTimeMillis() - (mutable.value.rainSoon?.checkedAt ?: 0L) >= 15 * 60_000L) refreshNowcast()
            delay(60_000L)
        } }
    }
    /** 3.17: chuva na próxima hora no ponto do painel; consulta a cada 15 min enquanto o painel está aberto. */
    fun refreshNowcast() {
        val s = scope ?: return
        if (nowcastJob?.isActive == true) return
        nowcastJob = s.launch {
            val lat = mutable.value.latitude ?: -23.4809; val lon = mutable.value.longitude ?: -46.7261
            try {
                val result = withContext(Dispatchers.IO) { nowcast.check(lat, lon) }
                mutable.update { it.copy(rainSoon = result) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { mutable.update { it.copy(rainSoon = RainSoon(System.currentTimeMillis(), null, null, null, "Previsão indisponível")) } }
        }
    }
    fun stop() {
        handler.removeCallbacks(changed)
        if (observing) { runCatching { context.contentResolver.unregisterContentObserver(observer) }; observing = false }
        scope?.cancel(); scope = null; calendarJob = null; weatherJob = null; exchangeJob = null; nowcastJob = null; calendarPending = false
        mutable.update { it.copy(calendar = it.calendar.copy(loading = false), weatherStatus = it.weatherStatus.copy(loading = false), exchangeStatus=it.exchangeStatus.copy(loading=false)) }
    }
    fun observe() {
        if (scope != null && !observing && context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            observing = runCatching { context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer); true }.getOrDefault(false)
        }
    }
    fun refreshAll() { observe(); refreshBattery(); if(HealthMonitor.safeMode(context))return; val p=DockSettings.read(preferences).forDate(java.time.ZonedDateTime.now()); if(p.agenda||p.week)refreshCalendar(); if(p.weather)refreshWeather(); if(p.fx)refreshExchange() }
    fun refreshCalendar() {
        if(HealthMonitor.safeMode(context) || !(DockSettings.read(preferences).forDate(java.time.ZonedDateTime.now()).let{it.agenda||it.week}))return
        val s = scope ?: return
        if (calendarJob?.isActive == true) { calendarPending = true; return }
        calendarJob = s.launch {
            mutable.update { it.copy(calendar = it.calendar.copy(loading = true)) }
            try {
                if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
                    mutable.update { it.copy(events = emptyList(), tomorrowEvents = emptyList(), weekEvents=emptyList(),ignoredEvents=emptyList(), agendaDate = null, calendar = ServiceStatus(error = "Permita acesso ao calendário"), calendarSource = "") }
                } else {
                    val result = withContext(Dispatchers.IO) { calendarRepo.loadState() }
                    mutable.update { it.copy(events = result.events, tomorrowEvents = result.tomorrow,weekEvents=result.week,ignoredEvents=result.ignored, agendaDate = result.date, calendar = ServiceStatus(System.currentTimeMillis()),
                        calendarSource = if (result.names.isEmpty()) "Nenhum calendário visível" else result.names.joinToString(" · ")) }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { HealthMonitor.record(context,"Agenda",e); mutable.update { it.copy(calendar = it.calendar.copy(error = "Falha no Calendar Provider", loading = false)) } }
            finally {
                if (scope === s) calendarJob = null
                if (calendarPending && scope === s) { calendarPending = false; handler.post(changed) }
            }
        }
    }
    fun refreshWeather() {
        if(HealthMonitor.safeMode(context) || ThermalGate.stage>=2 || !DockSettings.read(preferences).forDate(java.time.ZonedDateTime.now()).weather)return
        val s = scope ?: return
        if (weatherJob?.isActive == true) return
        weatherJob = s.launch {
            mutable.update { it.copy(weatherStatus = it.weatherStatus.copy(loading = true)) }
            try {
                val coords = lastLocation ?: locationRepo.getCurrent()?.also { lastLocation = it }
                val label = if (coords == null) "Pirituba · localização padrão" else "Localização do Android"
                val payload = withContext(Dispatchers.IO) { weatherRepo.fetch(coords?.latitude ?: -23.4809, coords?.longitude ?: -46.7261) }
                val stamp = System.currentTimeMillis()
                val snapshot = weatherRepo.parse(payload, stamp)
                mutable.update { it.copy(weather = snapshot, weatherStatus = ServiceStatus(stamp), location = label,latitude=coords?.latitude ?: -23.4809,longitude=coords?.longitude ?: -46.7261) }
                cache.edit().putString("forecast", payload.forecast.toString()).putString("air", payload.air?.toString())
                    .putLong("timestamp", stamp).putString("location", label).putString("lat",(coords?.latitude ?: -23.4809).toString()).putString("lon",(coords?.longitude ?: -46.7261).toString()).apply()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { HealthMonitor.record(context,"Clima",e); mutable.update { it.copy(weatherStatus = it.weatherStatus.copy(error = "Falha na atualização do clima", loading = false)) } }
        }
    }
    fun refreshExchange() {
        if(HealthMonitor.safeMode(context) || ThermalGate.stage>=2)return
        val s=scope ?: return
        if(exchangeJob?.isActive==true) return
        exchangeJob=s.launch {
            mutable.update { it.copy(exchangeStatus=it.exchangeStatus.copy(loading=true)) }
            try {
                val quote=withContext(Dispatchers.IO){exchangeRepo.fetch()}
                val stamp=System.currentTimeMillis()
                mutable.update { it.copy(exchange=quote,exchangeStatus=ServiceStatus(stamp)) }
                cache.edit().putString("exchange_bid",quote.bid.toString()).putLong("exchange_stamp",quote.sourceMillis).putLong("exchange_updated",stamp).apply()
            } catch(e:CancellationException){throw e}
            catch(e:Exception){HealthMonitor.record(context,"Dólar",e);mutable.update{it.copy(exchangeStatus=it.exchangeStatus.copy(error="Cotação indisponível",loading=false))}}
        }
    }
    fun refreshBattery() { try {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (i == null) { mutable.update { it.copy(batteryStatus = it.batteryStatus.copy(error = "Bateria indisponível")) }; return }
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1).takeIf{it>=0}?.let{it!=0} ?: when (i.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)) {
            BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
            BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
            else -> null
        }
        val temp = if (i.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f else null
        mutable.update { it.copy(battery = BatteryInfo(percent, plugged, temp), batteryStatus = ServiceStatus(System.currentTimeMillis())) }
    } catch(e:Exception){ HealthMonitor.record(context,"Bateria",e); mutable.update{it.copy(batteryStatus=ServiceStatus(error="Falha na leitura da bateria"))} } }
    fun camera(error: String? = null) { if(error!=null)HealthMonitor.record(context,"Câmera RTSP"); mutable.update { it.copy(cameraStatus = ServiceStatus(System.currentTimeMillis(), error)) } }
}
