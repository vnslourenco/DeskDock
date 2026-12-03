package com.deskdock.app.data

import com.deskdock.app.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

class WeatherRepository {
    data class Payload(val forecast: JSONObject, val air: JSONObject?)
    fun fetch(latitude: Double, longitude: Double): Payload {
        val query = "latitude=$latitude&longitude=$longitude&timezone=auto"
        val forecast = getJson("https://api.open-meteo.com/v1/forecast?$query" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,is_day" +
            "&hourly=temperature_2m,weather_code,is_day,precipitation_probability,precipitation,uv_index,wind_gusts_10m" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max&forecast_days=4")
        val air = runCatching { getJson("https://air-quality-api.open-meteo.com/v1/air-quality?$query&current=us_aqi,pm2_5") }.getOrNull()
        return Payload(forecast, air)
    }
    private fun getJson(endpoint: String): JSONObject {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000; readTimeout = 8_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "DeskDock/3.0")
        }
        return try {
            check(connection.responseCode in 200..299) { "HTTP " + connection.responseCode }
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }
    fun parse(payload: Payload, timestamp: Long): WeatherSnapshot {
        val root = payload.forecast
        val current = root.getJSONObject("current")
        val hourly = root.getJSONObject("hourly")
        val daily = root.getJSONObject("daily")
        val times = hourly.getJSONArray("time")
        val currentHour = current.getString("time").take(13) + ":00"
        val index = (0 until times.length()).firstOrNull { times.optString(it) >= currentHour } ?: times.length()
        fun JSONObject.number(key: String): Double? = if (isNull(key)) null else optDouble(key).takeIf { it.isFinite() }
        fun JSONObject.numAt(key: String, i: Int): Double? = optJSONArray(key)?.let {
            if (i !in 0 until it.length() || it.isNull(i)) null else it.optDouble(i).takeIf { n -> n.isFinite() }
        }
        fun JSONObject.intAt(key: String, i: Int) = numAt(key, i)?.roundToInt()
        fun JSONObject.timeAt(key: String, i: Int) = optJSONArray(key)?.let {
            if (it.isNull(i)) null else it.optString(i).substringAfter('T').take(5).takeIf { t -> t.length == 5 }
        }
        val hours = (index until minOf(index + 6, times.length())).map { i ->
            HourlyForecast(times.getString(i).substringAfter('T').take(5), hourly.intAt("temperature_2m", i),
                hourly.intAt("precipitation_probability", i), hourly.intAt("weather_code", i),
                hourly.intAt("is_day", i)?.let { it == 1 }, hourly.numAt("precipitation",i),
                runCatching { java.time.LocalDateTime.parse(times.getString(i)).atZone(java.time.ZoneId.of(root.optString("timezone",java.time.ZoneId.systemDefault().id))).toInstant().toEpochMilli() }.getOrNull(),hourly.numAt("wind_gusts_10m",i))
        }
        val dates = daily.getJSONArray("time")
        val formatter = DateTimeFormatter.ofPattern("EEE", Locale("pt", "BR"))
        val today = current.getString("time").take(10)
        val todayIndex = (0 until dates.length()).firstOrNull { dates.optString(it) == today } ?: 0
        val days = (todayIndex + 1 until minOf(todayIndex + 4, dates.length())).map { i ->
            DailyForecast(LocalDate.parse(dates.getString(i)).format(formatter), daily.intAt("temperature_2m_max", i),
                daily.intAt("temperature_2m_min", i), daily.intAt("precipitation_probability_max", i), daily.intAt("weather_code", i))
        }
        val air = payload.air?.optJSONObject("current")
        return WeatherSnapshot(current.number("temperature_2m")?.roundToInt(),
            current.number("apparent_temperature")?.roundToInt(), current.number("weather_code")?.toInt(),
            daily.intAt("temperature_2m_max", todayIndex), daily.intAt("temperature_2m_min", todayIndex), hours, days,
            hourly.numAt("uv_index", index), air?.number("us_aqi")?.roundToInt(), air?.number("pm2_5")?.roundToInt(),
            daily.timeAt("sunrise", todayIndex), daily.timeAt("sunset", todayIndex), current.number("relative_humidity_2m")?.roundToInt(),
            timestamp, current.number("is_day")?.let { it == 1.0 }, hourly.intAt("precipitation_probability", index))
    }
}
