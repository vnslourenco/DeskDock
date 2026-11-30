package com.deskdock.app
import com.deskdock.app.util.RadarViewport
import org.junit.Assert.*
import org.junit.Test
class RadarViewportTest{
    @Test fun localAndRegion(){
        val local=RadarViewport.view(RadarViewport.LOCAL);val region=RadarViewport.view(RadarViewport.REGION)
        assertTrue(local.km in 50.0..60.0)
        assertTrue(region.km in 100.0..115.0)
        assertEquals(RadarViewport.PIRITUBA_LAT,local.lat,0.0001)
        assertEquals(RadarViewport.LAT,region.lat,0.0001)
        assertTrue(local.width>local.height)
        assertEquals(7,RadarViewport.MAX_RADAR)
    }
}