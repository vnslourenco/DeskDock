package com.deskdock.app
import com.deskdock.app.util.RadarFreshness
import org.junit.Assert.*
import org.junit.Test
class RadarForecastTest{
 @Test fun strictlyFuture(){assertEquals(listOf(10600L,11200L,13600L),RadarFreshness.future(listOf(9400L,10000L,11200L,10600L,13600L,14200L,10600L),10000L))}
 @Test fun noHistoricalFallback(){assertTrue(RadarFreshness.future(listOf(100L,200L,300L),300L).isEmpty())}
 @Test fun horizonAndMemoryBound(){val frames=(1L..12L).map{10000L+it*300};assertEquals(6,RadarFreshness.future(frames,10000L).size);assertTrue(RadarFreshness.future(frames,10000L).all{it>10000L && it<=13600L})}
}
