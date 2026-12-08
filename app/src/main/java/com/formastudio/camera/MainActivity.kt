package com.formastudio.camera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.*

class MainActivity : ComponentActivity() {
    private val worker=Executors.newSingleThreadExecutor()
    private val refWorker=Executors.newSingleThreadExecutor()
    private lateinit var vision: Vision
    private lateinit var refVision: Vision
    private var provider: ProcessCameraProvider?=null
    private var preview: PreviewView?=null
    private var capture: ImageCapture?=null
    private var tts: TextToSpeech?=null
    private var voiceReady=false
    private var lastSpoken=""
    private var lastSpeech=0L
    private var lastReady=false
    private var sample by mutableStateOf<Sample?>(null)
    private var reference by mutableStateOf<Bitmap?>(null)
    private var target by mutableStateOf(PoseTarget(0f))
    private var referenceTarget: PoseTarget?=null
    private var reversePose by mutableStateOf(false)
    private var cameraMirror by mutableStateOf(false)
    private var matchFraming by mutableStateOf(true)
    private var mode by mutableStateOf("ÖN")
    private var guide by mutableStateOf(Guide("Kamera hazırlanıyor."))
    private var status by mutableStateOf("")
    private var voice by mutableStateOf(true)
    private var armed by mutableStateOf(false)
    private var shooting by mutableStateOf(false)
    private var loading by mutableStateOf(false)
    private var overlay by mutableStateOf(true)
    private var permission by mutableStateOf(false)
    private var refId=0
    private val gate=StableGate()
    private val main by lazy { ContextCompat.getMainExecutor(this) }
    private val picker=registerForActivityResult(ActivityResultContracts.GetContent()){uri -> uri?.let(::loadReference)}
    private val request=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){result ->
        permission=ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
        if(permission) startCamera() else status="Kamera izni gerekli."
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        enableEdgeToEdge()
        vision=Vision();refVision=Vision()
        tts=TextToSpeech(this){result ->
            if(result==TextToSpeech.SUCCESS) {
                val engine=tts
                voiceReady=engine!=null && engine.setLanguage(Locale.forLanguageTag("tr-TR"))>=TextToSpeech.LANG_AVAILABLE
                if(!voiceReady) status="Türkçe ses paketi bulunamadı; ekrandaki rehberi kullan."
            }
        }
        permission=ContextCompat.checkSelfPermission(this,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
        setContent { MaterialTheme(colorScheme=darkColorScheme(primary=Color(0xFFD0E3D7),surface=Color(0xFF14161A),background=Color(0xFF0C0E10),onSurface=Color(0xFFE9E9EB))) { Studio() } }
        if(!permission) askPermission()
    }
    private fun askPermission(){
        val perms=mutableListOf(Manifest.permission.CAMERA)
        if(Build.VERSION.SDK_INT==28) perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        request.launch(perms.toTypedArray())
    }
    private fun startCamera(){
        val view=preview ?: return
        if(!permission || isDestroyed) return
        val future=ProcessCameraProvider.getInstance(this)
        future.addListener({
            if(isDestroyed) return@addListener
            try {
                val p=future.get();provider=p
                val pr=Preview.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3).build()
                val a=ImageAnalysis.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                val c=ImageCapture.Builder().setTargetAspectRatio(AspectRatio.RATIO_4_3)
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                pr.setSurfaceProvider(view.surfaceProvider)
                a.setAnalyzer(worker){ frame ->
                    try {
                        val raw=frame.toBitmap()
                        val angle=frame.imageInfo.rotationDegrees
                        val b=if(angle==0) raw else Bitmap.createBitmap(raw,0,0,raw.width,raw.height,Matrix().apply{postRotate(angle.toFloat())},true)
                        val s=vision.analyze(b)
                        main.execute { if(!isDestroyed) accept(s) }
                    } catch(e:Exception){main.execute { if(!isDestroyed){accept(null);status="Görüntü analizi yapılamadı."} }}
                    finally { frame.close() }
                }
                p.unbindAll()
                p.bindToLifecycle(this,CameraSelector.DEFAULT_FRONT_CAMERA,pr,a,c)
                capture=c
            }catch(e:Exception){status="Ön kamera açılamadı: "+(e.localizedMessage ?: "")}
        },main)
    }
    private fun loadReference(uri:Uri){
        val id=++refId
        armed=false; gate.reset(); resetSpeech(); loading=true;status="Referans analiz ediliyor…"
        refWorker.execute {
            try {
                val b=ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver,uri)){decoder,info,_->
                    decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
                    val longest=max(info.size.width,info.size.height)
                    if(longest>1400) decoder.setTargetSampleSize(ceil(longest/1400.0).toInt())
                }
                val s=refVision.analyze(b)
                main.execute {
                    if(id!=refId || isDestroyed) return@execute
                    loading=false
                    if(s==null){status="Referansta tek ve görünür bir yüz gerekli.";return@execute}
                    reference=b;referenceTarget=s.target.cropToPortrait(b.width,b.height)
                    reversePose=false;matchFraming=true;mode="REFERANS"
                    status="Referans hazır • Yüz açısı ve varsa omuzlar"
                    applyReference()
                    gate.reset()
                }
            }catch(e:Exception){main.execute {if(id==refId && !isDestroyed){loading=false;status="Referans açılamadı."}}}
        }
    }
    private fun applyReference(){
        val p=referenceTarget ?: return
        val oriented=p.referenceGoal(reversePose)
        val validFrame=oriented.centerX?.let{it in 0.1f..0.9f}==true &&
            oriented.centerY?.let{it in 0.1f..0.9f}==true && oriented.size?.let{it in 0.16f..0.78f}==true
        target=if(matchFraming && validFrame) oriented else oriented.copy(centerX=null,centerY=null,size=null)
        if(matchFraming && !validFrame) status="Referans kadrajı bu kameraya uygun değil; yalnız poz eşleştiriliyor."
        armed=false;gate.reset();resetSpeech()
        guide=Guidance.evaluate(target,sample)
    }
    private fun preset(name:String,yaw:Float){
        refId++;loading=false;mode=name;reference=null;referenceTarget=null;reversePose=false
        target=PoseTarget(yaw);armed=false;gate.reset();resetSpeech();guide=Guidance.evaluate(target,sample);status=""
    }
    private fun accept(s:Sample?){
        sample=s
        guide=Guidance.evaluate(target,s)
        if(!shooting && !loading && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)){
            val now=SystemClock.elapsedRealtime()
            val elapsed=now-lastSpeech
            if(voice && voiceReady && tts?.isSpeaking!=true &&
                ((guide.text!=lastSpoken && elapsed>=1400L) || (!guide.ready && elapsed>=6500L) || (guide.ready && !lastReady))){
                speak(guide.text)
            }
            lastReady=guide.ready
        }
        if(armed && !shooting && !loading && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)){
            if(gate.update(guide.ready,SystemClock.elapsedRealtime())){
                armed=false;gate.reset();takePhoto()
            }
        }else gate.reset()
    }
    private fun resetSpeech(){tts?.stop();lastSpoken="";lastSpeech=0L;lastReady=false}
    private fun speak(text:String){
        if(!voice || !voiceReady)return
        tts?.speak(text,TextToSpeech.QUEUE_FLUSH,null,"forma")
        lastSpoken=text;lastSpeech=SystemClock.elapsedRealtime()
    }
    private fun takePhoto(){
        val c=capture ?: return
        if(shooting)return
        if(Build.VERSION.SDK_INT==28 && ContextCompat.checkSelfPermission(this,Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED){askPermission();return}
        shooting=true;armed=false;gate.reset()
        val values=ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME,"Forma_"+System.currentTimeMillis()+".jpg")
            put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
            if(Build.VERSION.SDK_INT>=29) put(MediaStore.Images.Media.RELATIVE_PATH,Environment.DIRECTORY_PICTURES+"/Forma Studio")
        }
        val metadata=ImageCapture.Metadata().apply{isReversedHorizontal=false}
        val options=ImageCapture.OutputFileOptions.Builder(contentResolver,MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values).setMetadata(metadata).build()
        c.takePicture(options,main,object:ImageCapture.OnImageSavedCallback{
            override fun onImageSaved(result:ImageCapture.OutputFileResults){shooting=false;status="Fotoğraf galeriye kaydedildi.";speak("Fotoğraf çekildi.")}
            override fun onError(exception:ImageCaptureException){shooting=false;status="Çekim başarısız: "+exception.message}
        })
    }
    @Composable private fun Studio(){
        val muted=Color(0xFF9FA5AB)
        val good=Color(0xFFB6D8C4)
        val amber=Color(0xFFDCC4A0)
        Column(Modifier.fillMaxSize().background(Color(0xFF0C0E10)).safeDrawingPadding().padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text("F O R M A",fontSize=24.sp,fontWeight=FontWeight.Light,letterSpacing=3.sp)
                    Text("IDENTITY STUDIO",color=muted,fontSize=10.sp,letterSpacing=2.sp)
                }
                TextButton(onClick={voice=!voice;resetSpeech()}){Text(if(voice)"SES AÇIK" else "SES KAPALI",fontSize=11.sp)}
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF17191C),RoundedCornerShape(20.dp)),contentAlignment=Alignment.Center){
                if(permission){
                    AndroidView(factory={ctx->PreviewView(ctx).apply{scaleType=PreviewView.ScaleType.FIT_CENTER;implementationMode=PreviewView.ImplementationMode.COMPATIBLE;preview=this;post{startCamera()}}},update={it.scaleX=if(cameraMirror)1f else -1f},modifier=Modifier.fillMaxSize())
                    if(overlay) Canvas(Modifier.fillMaxSize()){
                        // CameraX front preview is mirrored; view scale and projected axes share cameraMirror.
                        val pw=min(size.width,size.height*.75f)
                        val ph=pw/.75f
                        val origin=Offset((size.width-pw)/2,(size.height-ph)/2)
                        fun axis(raw:PoseTarget,tint:Color,ghost:Boolean){
                            val p=raw.forPreview(cameraMirror)
                            val cx=p.centerX ?: .5f
                            val cy=p.centerY ?: .45f
                            val c=origin+Offset(cx*pw,cy*ph)
                            val w=(p.size ?: .42f)*pw
                            val a=-p.roll*PI.toFloat()/180
                            val d=Offset(cos(a)*w*.57f,sin(a)*w*.57f)
                            val u=Offset(-sin(a)*w*.44f,cos(a)*w*.44f)
                            val nose=Offset(sin(p.yaw*PI.toFloat()/180)*w*.34f,-sin(p.pitch*PI.toFloat()/180)*w*.20f)
                            drawLine(tint,c-d,c+d,if(ghost)1.dp.toPx() else 2.dp.toPx())
                            drawLine(tint,c-u+nose,c+u+nose,1.dp.toPx())
                            drawLine(tint,c,c+nose,2.dp.toPx())
                            drawCircle(tint,2.5.dp.toPx(),c+nose)
                            if(ghost) drawCircle(tint,w*.63f,c,style=Stroke(1.dp.toPx()))
                            else drawCircle(tint,3.dp.toPx(),c)
                        }
                        axis(target,Color.White.copy(alpha=.48f),true)
                        sample?.target?.let { axis(it,if(guide.ready)good else amber,false) }
                    }
                }else Button(onClick={askPermission()}){Text("Kameraya izin ver")}
                reference?.let { b ->
                    Image(b.asImageBitmap(),contentDescription="Hedef poz",modifier=Modifier.align(Alignment.TopEnd).padding(10.dp).width(78.dp).height(108.dp).graphicsLayer{scaleX=if(reversePose.xor(cameraMirror))-1f else 1f}.border(1.dp,good,RoundedCornerShape(6.dp)))
                }
                Text(if(armed)"● AUTO" else "FRONT • NATURAL",color=if(armed)good else Color.White,modifier=Modifier.align(Alignment.TopStart).padding(12.dp).background(Color(0xAA101216),RoundedCornerShape(8.dp)).padding(8.dp),fontSize=11.sp)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                listOf("SOL" to 45f,"ÖN" to 0f,"SAĞ" to -45f).forEach{(n,y)->
                    FilterChip(selected=mode==n,onClick={preset(n,y)},label={Text(n,fontSize=11.sp)})
                }
                TextButton(onClick={picker.launch("image/*")},enabled=!shooting){Text("REFERANS",fontSize=11.sp)}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton(onClick={cameraMirror=!cameraMirror}){Text(if(cameraMirror)"Kamera: ayna" else "Kamera: gerçek",fontSize=11.sp)}
                if(reference!=null){
                    TextButton(onClick={reversePose=!reversePose;applyReference()}){Text(if(reversePose)"Poz: ters" else "Poz: özgün",fontSize=11.sp)}
                    TextButton(onClick={matchFraming=!matchFraming;applyReference()}){Text(if(matchFraming)"Kadraj: açık" else "Kadraj: kapalı",fontSize=11.sp)}
                }
            }
            val s=sample
            Surface(color=Color(0xFF171A1D),shape=RoundedCornerShape(16.dp)){
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
                    Text(if(loading)"Referans analiz ediliyor…" else guide.text,color=if(guide.ready)good else amber,fontSize=16.sp,fontWeight=FontWeight.Medium)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        Metric("DÖNÜŞ",s?.target?.yaw,target.yaw)
                        Metric("ÇENE",s?.target?.pitch,target.pitch)
                        Metric("EĞİM",s?.target?.roll,target.roll)
                    }
                    Text(if(s==null)"Işık ve netlik: ölçüm yok" else "Işık ${s.mean.toInt()}/255  ·  Kenar detayı ${s.sharp.toInt()}",color=muted,fontSize=11.sp)
                }
            }
            if(status.isNotBlank())Text(status,color=muted,fontSize=11.sp,maxLines=2)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceEvenly){
                OutlinedButton(onClick={armed=!armed;gate.reset();resetSpeech();if(armed)speak(guide.text)},enabled=permission&&!loading&&!shooting){Text(if(armed)"DURDUR" else "AUTO")}
                FilledIconButton(onClick={takePhoto()},enabled=permission&&!shooting&&!loading,modifier=Modifier.size(60.dp),shape=CircleShape){Box(Modifier.size(42.dp).border(2.dp,Color(0xFF101412),CircleShape))}
                TextButton(onClick={overlay=!overlay}){Text("REHBER")}
            }
        }
    }
    @Composable private fun Metric(name:String,current:Float?,goal:Float){
        Column{Text(name,color=Color(0xFF92999F),fontSize=10.sp);Text((current?.let{"${it.roundToInt()}°"}?:"—")+" / ${goal.roundToInt()}°",fontSize=15.sp)}
    }
    override fun onStop(){armed=false;gate.reset();resetSpeech();super.onStop()}
    override fun onDestroy(){
        provider?.unbindAll();tts?.shutdown()
        worker.execute{vision.close()};refWorker.execute{refVision.close()}
        worker.shutdown();refWorker.shutdown()
        super.onDestroy()
    }
}
