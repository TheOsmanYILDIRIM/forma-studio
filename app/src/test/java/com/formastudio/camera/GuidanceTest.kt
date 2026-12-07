package com.formastudio.camera
import org.junit.Assert.*
import org.junit.Test
class GuidanceTest {
    private val p=PoseTarget(0f,size=.4f)
    private val good=Sample(p,120f,0f,0f,10f,12f,true)
    @Test fun anatomicalDirection(){assertTrue(Guidance.evaluate(p.copy(yaw=20f),good).text.contains("soluna"));assertTrue(Guidance.evaluate(p.copy(yaw=-20f),good).text.contains("sağına"))}
    @Test fun mirror(){val t=PoseTarget(20f,3f,5f,8f,.3f,.2f);assertEquals(-20f,t.mirrored().yaw,.001f);assertEquals(.8f,t.mirrored().centerX!!,.001f);assertEquals(3f,t.mirrored().pitch,.001f)}
    @Test fun qualityGate(){assertTrue(Guidance.evaluate(p,good).ready);assertFalse(Guidance.evaluate(p,good.copy(dark=.5f)).ready);assertFalse(Guidance.evaluate(p,good.copy(eyesOpen=false)).ready);assertFalse(Guidance.evaluate(p,null).ready)}
    @Test fun portraitCrop(){val t=PoseTarget(0f,centerX=.5f,centerY=.25f,size=.4f).cropToPortrait(1000,1500);assertEquals(.5f,t.centerX!!,.001f);assertEquals(.21875f,t.centerY!!,.001f);assertEquals(.4f,t.size!!,.001f)}
    @Test fun rejectUncertain(){assertFalse(Guidance.evaluate(p,good.copy(eyesOpen=null)).ready);assertFalse(Guidance.evaluate(p,good.copy(mean=Float.NaN)).ready)}
    @Test fun continuity(){val g=StableGate();assertFalse(g.update(true,0));assertFalse(g.update(true,500));assertFalse(g.update(true,1000));assertTrue(g.update(true,1500));assertFalse(g.update(false,1600));assertFalse(g.update(true,2000));assertFalse(g.update(true,4000))}
}
