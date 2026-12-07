package com.formastudio.camera

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.util.concurrent.TimeUnit
import kotlin.math.*

class Vision : AutoCloseable {
    private val face = FaceDetection.getClient(FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL).build())
    private val pose = PoseDetection.getClient(PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE).build())
    fun analyze(bitmap: Bitmap): Sample? {
        val image=InputImage.fromBitmap(bitmap,0)
        val ft=face.process(image)
        val pt=pose.process(image)
        val faces=Tasks.await(ft, 5, TimeUnit.SECONDS)
        val body=try { Tasks.await(pt, 5, TimeUnit.SECONDS) } catch (_: Exception) { null }
        if(faces.size!=1) return null
        val f=faces[0]
        val r=f.boundingBox
        val l=body?.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
        val s=body?.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)
        val shoulders = l!=null && s!=null && l.inFrameLikelihood>.7f && s.inFrameLikelihood>.7f
        val shoulder=if(shoulders) atan2(l!!.position.y-s!!.position.y,l.position.x-s.position.x)*180f/PI.toFloat() else null
        val depth=if(shoulders) (l!!.position3D.z-s!!.position3D.z)/max(1f,hypot(l.position.x-s.position.x,l.position.y-s.position.y)) else null
        val q=quality(bitmap,r)
        val eyes=listOfNotNull(f.leftEyeOpenProbability,f.rightEyeOpenProbability).let { if(it.size==2) it.all { v -> v>.45f } else null }
        return Sample(PoseTarget(f.headEulerAngleY,f.headEulerAngleX,f.headEulerAngleZ,shoulder,depth,
            r.exactCenterX()/bitmap.width,r.exactCenterY()/bitmap.height,r.width().toFloat()/bitmap.width),
            q[0],q[1],q[2],q[3],q[4],eyes)
    }
    private fun quality(b: Bitmap, bounds: Rect): FloatArray {
        val r=Rect(bounds)
        r.inset((r.width()*.17f).toInt(),(r.height()*.13f).toInt())
        if(!r.intersect(0,0,b.width,b.height) || r.width()<4 || r.height()<4) return floatArrayOf(0f,1f,0f,0f,0f)
        val crop=Bitmap.createBitmap(b,r.left,r.top,r.width(),r.height())
        val small=Bitmap.createScaledBitmap(crop,96,96,true)
        val pixels=IntArray(96*96); small.getPixels(pixels,0,96,0,0,96,96)
        val y=FloatArray(pixels.size){i->val c=pixels[i]; .2126f*((c shr 16) and 255)+.7152f*((c shr 8) and 255)+.0722f*(c and 255)}
        var edges=0f; var left=0f; var right=0f
        for(j in 0..95) for(i in 0..95) {
            val k=j*96+i
            if(i<48) left+=y[k] else right+=y[k]
            if(i in 1..94 && j in 1..94) edges+=abs(4*y[k]-y[k-1]-y[k+1]-y[k-96]-y[k+96])
        }
        return floatArrayOf(y.average().toFloat(),y.count{it<25}.toFloat()/y.size,y.count{it>247}.toFloat()/y.size,
            abs(left-right)/(96*48),edges/(94*94))
    }
    override fun close(){face.close();pose.close()}
}
