package com.deskdock.app
import com.deskdock.app.util.RadarFreshness
import org.junit.Test
import org.junit.Assert.*
class RadarFreshnessTest {
    private val now=100_000L
    @Test fun newestEvenIfUnsorted(){assertEquals(listOf(99_000L),RadarFreshness.select(listOf(99_000L,90_000L,98_400L),false,now))}
    @Test fun thirtyMinuteWindow(){assertEquals(listOf(97_200L,97_800L,98_400L,99_000L),RadarFreshness.select(listOf(99_000L,90_000L,97_200L,97_800L,98_400L,98_400L),true,now))}
    @Test fun oldSourceIsNotPretendedFresh(){assertEquals(listOf(90_000L),RadarFreshness.select(listOf(90_000L),false,now));assertEquals(166L,RadarFreshness.ageMinutes(90_000_000L,100_000_000L))}
    @Test fun invalidTimes(){assertTrue(RadarFreshness.select(listOf(0L,-1L,101_000L),false,now).isEmpty())}
}
