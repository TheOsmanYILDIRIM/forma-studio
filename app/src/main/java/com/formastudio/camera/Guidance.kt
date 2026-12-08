package com.formastudio.camera

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.atan

data class PoseTarget(val yaw: Float, val pitch: Float = 0f, val roll: Float = 0f,
    val shoulder: Float? = null, val depth: Float? = null, val centerX: Float? = null,
    val centerY: Float? = null, val size: Float? = null) {
    fun mirrored() = copy(yaw=-yaw, roll=-roll, shoulder=shoulder?.unaryMinus(), depth=depth?.unaryMinus(), centerX=centerX?.let {1f-it})
}
/** Analysis and saved-photo targets use non-mirrored image coordinates.
 * UI reflection is independent of intentionally reversing the target pose.
 */
fun PoseTarget.forPreview(cameraMirror: Boolean): PoseTarget = if(cameraMirror) mirrored() else this
fun PoseTarget.referenceGoal(reversePose: Boolean): PoseTarget = if(reversePose) mirrored() else this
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
    // Numeric errors remain internal; natural instructions get finer near the target.
    private fun angularAmount(delta: Float): String = when {
        abs(delta) <= 8f -> "çok azıcık"
        abs(delta) <= 16f -> "hafifçe"
        abs(delta) <= 30f -> "biraz daha"
        else -> "daha fazla"
    }
    private fun spatialAmount(delta: Float): String = when {
        abs(delta) <= .16f -> "çok azıcık"
        abs(delta) <= .25f -> "hafifçe"
        abs(delta) <= .45f -> "biraz daha"
        else -> "daha fazla"
    }
    // Relative distance from projected face scale; no uncalibrated centimeters.
    private fun distance(current:Float,desired:Float):Guide {
        val fraction=current/desired-1f
        val amount=spatialAmount(fraction)
        return Guide(if(fraction<0f) "Kameraya $amount yaklaş." else "Kameradan $amount uzaklaş.")
    }
    fun evaluate(goal: PoseTarget, sample: Sample?): Guide {
        if (sample == null || !sample.valid) return Guide("Yüzünü kameraya göster. Başını öne çevir.")
        val p = sample.target
        if (listOf(p.yaw,p.pitch,p.roll,sample.mean,sample.dark,sample.clipped,sample.contrast,sample.sharp).any{!it.isFinite()}) return Guide("Ölçüm güvenilir değil. Sabit kal.")
        val size=p.size ?: return Guide("Yüzünü tamamen kadraja al.")
        if(!size.isFinite() || size<=0f) return Guide("Yüzünü tamamen kadraja al.")
        if (size < .16f || size > .78f) return distance(size,.42f)
        val yaw = goal.yaw-p.yaw
        val pitch = goal.pitch-p.pitch
        val roll = goal.roll-p.roll
        if (abs(yaw) > 4f) return Guide("Başını kendi ${if(yaw>0) "soluna" else "sağına"} ${angularAmount(yaw)} çevir.")
        if (abs(pitch) > 4f) return Guide("Çeneni ${angularAmount(pitch)} ${if(pitch>0) "kaldır" else "indir"}.")
        if (abs(roll) > 3f) return Guide("Başını ${if(roll>0) "sağ" else "sol"} omzuna doğru ${angularAmount(roll)} eğ.")
        if (abs(p.yaw) > 65f) return Guide("Tam profil ölçümü deneysel; otomatik çekim için daha öne dön.")
        if (goal.depth != null) {
            val d = p.depth ?: return Guide("İki omzunu da kadraja al.")
            if(!d.isFinite()) return Guide("Omuz ölçümü güvenilir değil.")
            if (abs(goal.depth-d)>.20f) {
                val approx=(atan(goal.depth)-atan(d))*180f/kotlin.math.PI.toFloat()
                return Guide("${if(goal.depth>d) "Sol" else "Sağ"} omzunu ${angularAmount(approx)} geriye al.")
            }
        }
        if (goal.shoulder != null) {
            val s = p.shoulder ?: return Guide("İki omzunu da kadraja al.")
            if(!s.isFinite()) return Guide("Omuz ölçümü güvenilir değil.")
            val delta=(goal.shoulder-s+540f)%360f-180f
            if (abs(delta)>8f) return Guide("${if(delta>0) "Sol" else "Sağ"} omzunu ${angularAmount(delta)} indir.")
        }
        val desired=goal.size ?: .42f
        if(desired.isFinite() && desired in 0.16f..0.78f && abs(size-desired) > (if(goal.size!=null) .06f else .10f)) return distance(size,desired)
        if(goal.centerX!=null && p.centerX!=null && abs(goal.centerX-p.centerX)>.07f) {
            val dx=goal.centerX-p.centerX
            return Guide("Kendi ${if(dx>0) "soluna" else "sağına"} ${spatialAmount(dx)} kay.")
        }
        if(goal.centerY!=null && p.centerY!=null && abs(goal.centerY-p.centerY)>.08f) {
            val dy=goal.centerY-p.centerY
            return Guide("${if(dy>0) "Aşağıya" else "Yukarıya"} doğru ${spatialAmount(dy)} hareket et.")
        }
        if (sample.dark > .26f || sample.mean < 55f) return Guide("Yüzüne daha fazla yumuşak ışık ver.")
        if (sample.clipped > .035f) return Guide("Yüzündeki parlak ışığı azalt.")
        if (sample.contrast > 65f) return Guide("Gölgedeki yanağına yumuşak ışık ekle.")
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
