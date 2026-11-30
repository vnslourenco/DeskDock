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
                weatherStatus = ServiceStatus(timestamp), location = cache.getString("location", "").orEmpty()) }
        }
    }
    fun start() {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        observe()
        s.launch {
            while (isActive) {
                mutable.update { it.copy(now = System.currentTimeMillis()) }
                delay(60_000L - System.currentTimeMillis() % 60_000L)
            }
        }
        s.launch { while (isActive) { refreshCalendar(); refreshBattery(); delay(60_000L) } }
        s.launch { while (isActive) {
            val status = mutable.value.weatherStatus
            if (status.error != null || status.updated == null || System.currentTimeMillis() - status.updated > 30 * 60_000L) refreshWeather()
            delay(60_000L)
        } }
    }
    fun stop() {
        handler.removeCallbacks(changed)
        if (observing) { runCatching { context.contentResolver.unregisterContentObserver(observer) }; observing = false }
        scope?.cancel(); scope = null; calendarJob = null; weatherJob = null; calendarPending = false
        mutable.update { it.copy(calendar = it.calendar.copy(loading = false), weatherStatus = it.weatherStatus.copy(loading = false)) }
    }
    fun observe() {
        if (scope != null && !observing && context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            observing = runCatching { context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer); true }.getOrDefault(false)
        }
    }
    fun refreshAll() { observe(); refreshCalendar(); refreshBattery(); refreshWeather() }
    fun refreshCalendar() {
        val s = scope ?: return
        if (calendarJob?.isActive == true) { calendarPending = true; return }
        calendarJob = s.launch {
            mutable.update { it.copy(calendar = it.calendar.copy(loading = true)) }
            try {
                if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
                    mutable.update { it.copy(events = emptyList(), tomorrowEvents = emptyList(), agendaDate = null, calendar = ServiceStatus(error = "Permita acesso ao calendário"), calendarSource = "") }
                } else {
                    val result = withContext(Dispatchers.IO) { calendarRepo.loadState() }
                    mutable.update { it.copy(events = result.events, tomorrowEvents = result.tomorrow, agendaDate = result.date, calendar = ServiceStatus(System.currentTimeMillis()),
                        calendarSource = if (result.names.isEmpty()) "Nenhum calendário visível" else result.names.joinToString(" · ")) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(calendar = it.calendar.copy(error = "Falha no Calendar Provider", loading = false)) } }
            finally {
                if (scope === s) calendarJob = null
                if (calendarPending && scope === s) { calendarPending = false; handler.post(changed) }
            }
        }
    }
    fun refreshWeather() {
        val s = scope ?: return
        if (weatherJob?.isActive == true) return
        weatherJob = s.launch {
            mutable.update { it.copy(weatherStatus = it.weatherStatus.copy(loading = true)) }
            try {
                val coords = lastLocation ?: locationRepo.getCurrent()?.also { lastLocation = it }
                val label = if (coords == null) "São Paulo · localização padrão" else "Localização do Android"
                val payload = withContext(Dispatchers.IO) { weatherRepo.fetch(coords?.latitude ?: -23.5505, coords?.longitude ?: -46.6333) }
                val stamp = System.currentTimeMillis()
                val snapshot = weatherRepo.parse(payload, stamp)
                mutable.update { it.copy(weather = snapshot, weatherStatus = ServiceStatus(stamp), location = label) }
                cache.edit().putString("forecast", payload.forecast.toString()).putString("air", payload.air?.toString())
                    .putLong("timestamp", stamp).putString("location", label).apply()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(weatherStatus = it.weatherStatus.copy(error = "Falha na atualização do clima", loading = false)) } }
        }
    }
    fun refreshBattery() {
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (i == null) { mutable.update { it.copy(batteryStatus = it.batteryStatus.copy(error = "Bateria indisponível")) }; return }
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else null
        val plugged = when (i.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)) {
            BatteryManager.BATTERY_STATUS_CHARGING, BatteryManager.BATTERY_STATUS_FULL -> true
            BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> false
            else -> null
        }
        val temp = if (i.hasExtra(BatteryManager.EXTRA_TEMPERATURE)) i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f else null
        mutable.update { it.copy(battery = BatteryInfo(percent, plugged, temp), batteryStatus = ServiceStatus(System.currentTimeMillis())) }
    }
    fun camera(error: String? = null) { mutable.update { it.copy(cameraStatus = ServiceStatus(System.currentTimeMillis(), error)) } }
}
