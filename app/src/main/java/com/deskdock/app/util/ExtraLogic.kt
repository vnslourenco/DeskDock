package com.deskdock.app.util
import com.deskdock.app.model.HourlyForecast
import kotlin.math.ceil

object ExtraLogic {
    fun heavyRain(hours:List<HourlyForecast>,now:Long):HourlyForecast? = hours.firstOrNull {
        it.atMillis != null && it.atMillis+3_600_000L>now && it.atMillis<now+6*3_600_000L &&
        ((it.precipitationMm ?: 0.0)>=7.5 || it.weatherCode in listOf(65,82,95,96,99))
    }
    fun secondsLeft(deadline:Long,now:Long):Long = ceil((deadline-now).coerceAtLeast(0)/1000.0).toLong()
    fun timerLabel(seconds:Long):String = java.lang.String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",seconds/3600,(seconds/60)%60,seconds%60)
}
