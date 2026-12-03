package com.deskdock.app.model

data class HourlyForecast(val hour: String, val temperatureC: Int?, val rainChance: Int?, val weatherCode: Int?, val isDay: Boolean? = null, val precipitationMm:Double?=null, val atMillis:Long?=null,val gustKmh:Double?=null)
data class DailyForecast(val dayLabel: String, val maxC: Int?, val minC: Int?, val rainChance: Int?, val weatherCode: Int?)
data class WeatherSnapshot(
    val temperatureC: Int?, val feelsLikeC: Int?, val weatherCode: Int?,
    val todayMaxC: Int?, val todayMinC: Int?,
    val hourly: List<HourlyForecast>, val nextDays: List<DailyForecast>,
    val uvIndex: Double? = null, val airQualityIndex: Int? = null, val pm25: Int? = null,
    val sunrise: String? = null, val sunset: String? = null, val humidityPercent: Int? = null,
    val updatedAtMillis: Long = System.currentTimeMillis(), val isDay: Boolean? = null,
    val rainChance: Int? = null
)
data class CalendarEvent(val title: String, val startMillis: Long, val endMillis: Long, val allDay: Boolean, val location: String? = null,val instanceKey:String="")
data class BatteryInfo(val percent: Int?, val charging: Boolean?, val temperatureC: Float? = null)
data class ServiceStatus(val updated: Long? = null, val error: String? = null, val loading: Boolean = false)
/** 3.17: chuva prevista no ponto do painel pelo nowcast (LibreWXR). minutes=null: sem chuva na próxima hora. */
data class RainSoon(val checkedAt:Long,val minutes:Int?,val intensity:String?,val frameTime:Long?,val error:String?=null)
data class ExchangeQuote(val bid:Double,val sourceMillis:Long)
data class DashboardState(
    val now: Long = System.currentTimeMillis(),
    val events: List<CalendarEvent> = emptyList(), val calendar: ServiceStatus = ServiceStatus(),
    val calendarSource: String = "", val weather: WeatherSnapshot? = null,
    val weatherStatus: ServiceStatus = ServiceStatus(), val location: String = "",
    val battery: BatteryInfo = BatteryInfo(null, null), val batteryStatus: ServiceStatus = ServiceStatus(),
    val cameraStatus: ServiceStatus = ServiceStatus(),
    val tomorrowEvents: List<CalendarEvent> = emptyList(), val agendaDate: String? = null,
    val exchange:ExchangeQuote?=null, val exchangeStatus:ServiceStatus=ServiceStatus(), val latitude:Double?=null, val longitude:Double?=null,val weekEvents:List<CalendarEvent> = emptyList(),val ignoredEvents:List<CalendarEvent> = emptyList(),val rainSoon:RainSoon?=null
)
