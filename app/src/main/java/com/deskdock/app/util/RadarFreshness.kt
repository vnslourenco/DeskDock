package com.deskdock.app.util

object RadarFreshness {
    const val WINDOW_SECONDS=30*60L
    const val STALE_MINUTES=30L
    // RainViewer timestamps are epoch seconds. Never trust array ordering.
    fun select(times:List<Long>,animate:Boolean,now:Long):List<Long>{
        val sorted=times.filter{it>0 && it<=now+60L}.distinct().sorted()
        val latest=sorted.lastOrNull() ?: return emptyList()
        return if(animate)sorted.filter{it>=latest-WINDOW_SECONDS}.takeLast(4) else listOf(latest)
    }
    // Only future valid times, never observations or forecast times already elapsed.
    fun future(times:List<Long>,now:Long):List<Long> =
        times.filter{it>now && it<=now+3600L}.distinct().sorted().take(6)
    fun ageMinutes(timestampMillis:Long,nowMillis:Long)=(nowMillis-timestampMillis).coerceAtLeast(0L)/60_000L
}
