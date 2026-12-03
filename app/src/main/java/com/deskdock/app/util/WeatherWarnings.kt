package com.deskdock.app.util
import com.deskdock.app.model.HourlyForecast
data class ForecastWarning(val kind:String,val hour:String,val at:Long)
object WeatherWarnings{
 fun upcoming(hours:List<HourlyForecast>,now:Long):List<ForecastWarning> = hours.filter{it.atMillis?.let{t->t in (now-3_600_000)..(now+6*3_600_000)}==true}.flatMap{h->
  buildList{
   fun warn(s:String){add(ForecastWarning(s,h.hour,h.atMillis!!))}
   if(h.weatherCode in listOf(95,96,99))warn("Trovoadas")
   if((h.precipitationMm ?: 0.0)>=7.5 || h.weatherCode in listOf(65,82))warn("Chuva intensa")
   if((h.gustKmh ?: 0.0)>=60)warn("Rajadas fortes")
   if((h.temperatureC ?: 0)>=35)warn("Calor intenso")
   if(h.temperatureC!=null && h.temperatureC<=5)warn("Frio intenso")
  }
 }.distinctBy{it.kind}
}
