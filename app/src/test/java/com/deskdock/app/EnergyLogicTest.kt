package com.deskdock.app
import com.deskdock.app.util.EnergyLogic
import org.junit.Assert.*
import org.junit.Test
class EnergyLogicTest{
 @Test fun thresholds(){assertEquals(1,EnergyLogic.stage(35f,0,true));assertEquals(2,EnergyLogic.stage(40f,1,true));assertEquals(3,EnergyLogic.stage(45f,2,true));assertEquals(3,EnergyLogic.stage(44f,3,true));assertEquals(2,EnergyLogic.stage(42f,3,true));assertEquals(0,EnergyLogic.stage(32f,2,true));assertEquals(0,EnergyLogic.stage(50f,3,false))}
 @Test fun brightness(){assertEquals(.1f,EnergyLogic.brightness(0f,10,65),.001f);assertEquals(.65f,EnergyLogic.brightness(1000f,10,65),.001f);assertEquals(.25f,EnergyLogic.cap(2),.001f)}
 @Test fun autonomy(){assertNull(EnergyLogic.remainingMinutes(0,600000,100,98));assertEquals(570L,EnergyLogic.remainingMinutes(0,1800000,100,95));assertNull(EnergyLogic.remainingMinutes(0,1800000,90,92))}
}
