package com.formastudio.camera

import kotlin.math.abs
import kotlin.math.min

data class PoseTarget(val yaw: Float, val pitch: Float = 0f, val roll: Float = 0f,
    val shoulder: Float? = null, val depth: Float? = null, val centerX: Float? = null,
    val centerY: Float? = null, val size: Float? = null) {
    fun mirrored() = copy(yaw=-yaw, roll=-roll, shoulder=shoulder?.unaryMinus(), depth=depth?.unaryMinus(), centerX=centerX?.let {1f-it})
}
/** Reproject an uncropped image into a centered 3:4 portrait composition. */
fun PoseTarget.cropToPortrait(width: Int, height: Int): PoseTarget {
    require(width>0 && height>0)
    val aspect=width.toFloat()/height
    val desired=.75f
    val sx=min(1f,desired/aspect)
    val sy=min(1f,aspect/desired)
    return copy(centerX=centerX?.let{(it-(1-sx)/2)/sx},
        centerY=centerY?.let{(it-(1-sy)/2)/sy},size=size?.div(sx))
}
data class Sample(val target: PoseTarget, val mean: Float, val dark: Float, val clipped: Float,
    val contrast: Float, val sharp: Float, val eyesOpen: Boolean?, val valid: Boolean = true)
data class Guide(val text: String, val ready: Boolean = false)
object Guidance {
    fun evaluate(goal: PoseTarget, sample: Sample?): Guide {
        if (sample == null || !sample.valid) return Guide("Yüzünü kameraya göster.")
        val p = sample.target
        if (listOf(p.yaw,p.pitch,p.roll,sample.mean,sample.dark,sample.clipped,sample.contrast,sample.sharp).any{!it.isFinite()}) return Guide("Ölçüm güvenilir değil. Sabit kal.")
        if (p.size == null || !p.size.isFinite() || p.size < .16f) return Guide("Kameraya biraz yaklaş.")
        if (p.size > .78f) return Guide("Kameradan uzaklaş.")
        if (sample.dark > .26f || sample.mean < 55f) return Guide("Yüzüne daha fazla yumuşak ışık ver.")
        if (sample.clipped > .035f) return Guide("Yüzündeki parlak ışığı azalt.")
        if (sample.contrast > 65f) return Guide("Gölgedeki yanağına yumuşak ışık ekle.")
        val yaw = goal.yaw-p.yaw
        val pitch = goal.pitch-p.pitch
        val roll = goal.roll-p.roll
        if (abs(yaw) > 4f) return Guide(if(yaw>0) "Başını kendi soluna çevir." else "Başını kendi sağına çevir.")
        if (abs(pitch) > 4f) return Guide(if(pitch>0) "Çeneni biraz kaldır." else "Çeneni biraz indir.")
        if (abs(roll) > 3f) return Guide(if(roll>0) "Başını sağ omzuna eğ." else "Başını sol omzuna eğ.")
        if (goal.depth != null) {
            val d = p.depth ?: return Guide("İki omzunu da kadraja al.")
            if (abs(goal.depth-d)>.20f) return Guide(if(goal.depth>d) "Sol omzunu geriye al." else "Sağ omzunu geriye al.")
        }
        if (goal.shoulder != null) {
            val s = p.shoulder ?: return Guide("İki omzunu da kadraja al.")
            if (abs(goal.shoulder-s)>8f) return Guide(if(goal.shoulder>s) "Sol omzunu biraz indir." else "Sağ omzunu biraz indir.")
        }
        if(goal.centerX!=null && p.centerX!=null && abs(goal.centerX-p.centerX)>.09f) return Guide(if(goal.centerX>p.centerX) "Kendi soluna biraz kay." else "Kendi sağına biraz kay.")
        if(goal.centerY!=null && p.centerY!=null && abs(goal.centerY-p.centerY)>.10f) return Guide(if(goal.centerY>p.centerY) "Kadraja göre biraz aşağı in." else "Kadraja göre biraz yüksel.")
        if(goal.size!=null && abs(goal.size-p.size)>.13f) return Guide(if(goal.size>p.size) "Kadraja göre biraz yaklaş." else "Kadraja göre biraz uzaklaş.")
        if (abs(p.yaw) > 65f) return Guide("Tam profil ölçümü deneysel; otomatik çekim için daha öne dön.")
        if (sample.eyesOpen == false) return Guide("Gözlerini açık tut.")
        if (abs(p.yaw)<25f && sample.eyesOpen == null) return Guide("Gözlerin net görünmüyor; yansımayı azalt.")
        if (sample.sharp < 4f) return Guide("Sabit kal, netlik yetersiz.")
        return Guide("Çok iyi. Sabit kal.", true)
    }
}
class StableGate(private val durationMs: Long = 1500) {
    private var start: Long? = null
    private var last: Long? = null
    fun reset() { start=null; last=null }
    fun update(ready: Boolean, now: Long): Boolean {
        if(!ready) { reset(); return false }
        if(last?.let { now-it>800 || now<it } == true) reset()
        last=now
        if(start==null) start=now
        return now-(start ?: now)>=durationMs
    }
}
