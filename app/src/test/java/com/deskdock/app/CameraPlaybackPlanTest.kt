package com.deskdock.app
import com.deskdock.app.util.*
import org.junit.Test
import org.junit.Assert.*
class CameraPlaybackPlanTest{
    @Test fun boundedFallback(){
        assertEquals(CameraAttempt.TCP_HW,CameraPlaybackPlan.next(0))
        assertEquals(CameraAttempt.UDP_HW,CameraPlaybackPlan.next(1))
        assertEquals(CameraAttempt.TCP_SW,CameraPlaybackPlan.next(2))
        assertEquals(CameraAttempt.UDP_SW,CameraPlaybackPlan.next(3))
        assertNull(CameraPlaybackPlan.next(4))
    }
    @Test fun playbackDuration(){assertEquals(30_000L,CameraPlaybackPlan.visibleMillis(30));assertEquals(10_000L,CameraPlaybackPlan.visibleMillis(1))}
}
