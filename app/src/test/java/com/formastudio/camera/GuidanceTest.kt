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
    @Test fun previewMirrorDoesNotChangeGoal(){
        val original=PoseTarget(25f,3f,-12f,8f,.3f,.65f,.4f,.42f)
        val goal=original.referenceGoal(false)
        assertEquals(original,goal)
        assertEquals(-25f,goal.forPreview(true).yaw,.001f)
        assertEquals(12f,goal.forPreview(true).roll,.001f)
        assertEquals(.35f,goal.forPreview(true).centerX!!,.001f)
        assertEquals(goal,goal.forPreview(true).forPreview(true))
        val reverse=original.referenceGoal(true)
        assertEquals(-25f,reverse.yaw,.001f)
        assertEquals(original,reverse.forPreview(true))
    }
    @Test fun naturalDirectionsAndAmount(){
        fun yaw(value:Float)=Guidance.evaluate(p.copy(yaw=value),good).text
        assertTrue(yaw(6f).contains("çok azıcık"))
        assertTrue(yaw(12f).contains("hafifçe"))
        assertTrue(yaw(23f).contains("biraz daha"))
        assertTrue(yaw(40f).contains("daha fazla"))
        assertTrue(yaw(-12f).contains("sağına"))
        assertTrue(Guidance.evaluate(p.copy(pitch=-12f),good).text.contains("hafifçe indir"))
        assertTrue(Guidance.evaluate(p.copy(roll=9f),good).text.contains("sağ omzuna"))
        assertTrue(Guidance.evaluate(p.copy(roll=-9f),good).text.contains("sol omzuna"))
        val close=Guidance.evaluate(p.copy(size=.5f),good.copy(target=p.copy(size=.4f)))
        assertEquals("Kameraya hafifçe yaklaş.",close.text)
        val far=Guidance.evaluate(p.copy(size=.4f),good.copy(target=p.copy(size=.5f)))
        assertEquals("Kameradan hafifçe uzaklaş.",far.text)
        assertFalse(close.ready); assertFalse(far.ready)
        val small=Guidance.evaluate(p.copy(size=.5f),good.copy(target=p.copy(size=.43f)))
        assertEquals("Kameraya çok azıcık yaklaş.",small.text)
        val frame=Guidance.evaluate(p.copy(centerX=.7f),good.copy(target=p.copy(centerX=.5f)))
        assertTrue(frame.text.contains("soluna hafifçe kay"))
        val shoulder=Guidance.evaluate(p.copy(shoulder=12f),good.copy(target=p.copy(shoulder=0f)))
        assertTrue(shoulder.text.contains("Sol omzunu hafifçe indir"))
        val messages=listOf(yaw(6f),yaw(12f),yaw(23f),yaw(40f),close.text,far.text,frame.text,shoulder.text)
        assertTrue(messages.none { it.contains("derece") || it.contains("yüzde") || it.any(Char::isDigit) })
        assertTrue(Guidance.evaluate(p.copy(yaw=3f),good).ready)
    }
    @Test fun continuity(){val g=StableGate();assertFalse(g.update(true,0));assertFalse(g.update(true,500));assertFalse(g.update(true,1000));assertTrue(g.update(true,1500));assertFalse(g.update(false,1600));assertFalse(g.update(true,2000));assertFalse(g.update(true,4000))}
}
