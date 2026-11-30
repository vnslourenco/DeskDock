package com.deskdock.app
import com.deskdock.app.util.RadarViewport
import org.junit.Assert.*
import org.junit.Test
class RadarViewportTest{
    @Test fun landscape(){
        val wide=RadarViewport.view(RadarViewport.LOCAL,2.5)
        assertEquals(1024,wide.width);assertEquals(410,wide.height)
        assertEquals(wide.x,wide.left+wide.width/2.0,0.001)
        assertEquals(wide.y,wide.top+wide.height/2.0,0.001)
        assertEquals(RadarViewport.view(RadarViewport.LOCAL).km,wide.km,0.001)
    }
    @Test fun localAndRegion(){
        val local=RadarViewport.view(RadarViewport.LOCAL);val region=RadarViewport.view(RadarViewport.REGION)
        assertTrue(local.km in 60.0..80.0)
        assertTrue(region.km>local.km*3.9)
        assertEquals(local.x,region.x*4,0.001)
        assertEquals(local.y,region.y*4,0.001)
        assertEquals(7,RadarViewport.MAX_RADAR)
    }
}