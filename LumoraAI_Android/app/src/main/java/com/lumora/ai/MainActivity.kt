package com.lumora.ai

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.ColorMatrix as AndroidColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

private data class PhotoLook(val name: String, val subtitle: String, val key: String)
private val looks = listOf(
    PhotoLook("Natural", "ألوان طبيعية", "natural"),
    PhotoLook("Golden", "دفء ذهبي", "golden"),
    PhotoLook("Noir", "أبيض وأسود", "noir"),
    PhotoLook("Vivid", "ألوان حيوية", "vivid"),
    PhotoLook("Cinematic", "طابع سينمائي", "cinematic"),
    PhotoLook("Matte", "درجات ناعمة", "matte")
)
private data class ShootTemplate(val name: String, val hint: String)
private val templates = listOf(
    ShootTemplate("Portrait", "ضع العينين قرب خط الثلث العلوي واترك مساحة باتجاه النظر."),
    ShootTemplate("Street", "راقب الخطوط القيادية وانتظر لحظة واضحة داخل الإطار."),
    ShootTemplate("Landscape", "وازن الأفق على أحد خطوط الثلث."),
    ShootTemplate("Architecture", "حافظ على استقامة الخطوط وابحث عن التماثل."),
    ShootTemplate("Golden Hour", "استفد من الضوء الجانبي والظلال الطويلة."),
    ShootTemplate("Night", "ثبّت الهاتف وراقب سطوع مصادر الضوء.")
)
private data class ManualCaps(
    val supported: Boolean = false,
    val isoMin: Int = 100,
    val isoMax: Int = 1600,
    val exposureMinNs: Long = 1_000_000L,
    val exposureMaxNs: Long = 100_000_000L,
    val minFocusDiopters: Float = 0f
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(7, 8, 11)
        window.navigationBarColor = android.graphics.Color.rgb(7, 8, 11)
        setContent { LumoraCamera() }
    }
}

@OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun LumoraCamera() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var showGrid by remember { mutableStateOf(true) }
    var showPro by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showTemplates by remember { mutableStateOf(true) }
    var videoMode by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var selectedLook by remember { mutableStateOf(looks.first()) }
    var selectedTemplate by remember { mutableStateOf(templates.first()) }
    var exposure by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }
    var exposureMin by remember { mutableIntStateOf(-2) }
    var exposureMax by remember { mutableIntStateOf(2) }
    var busy by remember { mutableStateOf(false) }
    var manualCaps by remember { mutableStateOf(ManualCaps()) }
    var iso by remember { mutableIntStateOf(200) }
    var shutterMs by remember { mutableFloatStateOf(10f) }
    var focusDistance by remember { mutableFloatStateOf(0f) }
    var manualActive by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/*")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(intent) }
                .onFailure { Toast.makeText(context, "تعذر فتح الصورة", Toast.LENGTH_SHORT).show() }
        }
    }

    LaunchedEffect(previewView, lensFacing, hasPermission, videoMode) {
        val view = previewView
        if (view != null && hasPermission) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                runCatching {
                    val provider = future.get()
                    provider.unbindAll()
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .build()
                    val recorder = Recorder.Builder()
                        .setQualitySelector(QualitySelector.from(Quality.HIGHEST, FallbackStrategy.higherQualityOrLowerThan(Quality.SD)))
                        .build()
                    val video = VideoCapture.withOutput(recorder)
                    val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                    val boundCamera = if (videoMode) {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, video)
                    } else {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                    }
                    imageCapture = if (videoMode) null else capture
                    videoCapture = if (videoMode) video else null
                    camera = boundCamera
                    exposureMin = boundCamera.cameraInfo.exposureState.exposureCompensationRange.lower
                    exposureMax = boundCamera.cameraInfo.exposureState.exposureCompensationRange.upper
                    exposure = boundCamera.cameraInfo.exposureState.exposureCompensationIndex.toFloat()
                    maxZoom = boundCamera.cameraInfo.zoomState.value?.maxZoomRatio ?: 4f
                    zoom = boundCamera.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                    val info = Camera2CameraInfo.from(boundCamera.cameraInfo)
                    val available = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    val manual = available?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
                    val isoRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                    val timeRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                    val minFocus = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                    manualCaps = ManualCaps(
                        supported = manual && isoRange != null && timeRange != null,
                        isoMin = isoRange?.lower ?: 100,
                        isoMax = isoRange?.upper ?: 1600,
                        exposureMinNs = timeRange?.lower ?: 1_000_000L,
                        exposureMaxNs = timeRange?.upper ?: 100_000_000L,
                        minFocusDiopters = minFocus
                    )
                    iso = manualCaps.isoMin.coerceAtLeast(100)
                    shutterMs = (manualCaps.exposureMinNs / 1_000_000f).coerceIn(1f, 30f)
                    manualActive = false
                }.onFailure {
                    Toast.makeText(context, "تعذر تشغيل الكاميرا: ${it.localizedMessage ?: "خطأ غير معروف"}", Toast.LENGTH_LONG).show()
                }
            }, ContextCompat.getMainExecutor(context))
        }
    }

    fun applyManualSettings(enable: Boolean = true) {
        val cam = camera ?: return
        if (!manualCaps.supported) return
        val builder = CaptureRequestOptions.Builder()
        if (enable) {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            builder.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso.coerceIn(manualCaps.isoMin, manualCaps.isoMax))
            val exposureNs = (shutterMs * 1_000_000f).toLong().coerceIn(manualCaps.exposureMinNs, manualCaps.exposureMaxNs)
            builder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposureNs)
            if (manualCaps.minFocusDiopters > 0f) {
                builder.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focusDistance.coerceIn(0f, manualCaps.minFocusDiopters))
            }
        } else {
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            builder.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
        Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(builder.build())
        manualActive = enable
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFE7C477), secondary = Color(0xFFB9A16D),
        background = Color(0xFF07080B), surface = Color(0xFF141720), onSurface = Color(0xFFF5F3EE)
    )) {
        Column(
            Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF11141B), Color(0xFF08090D), Color(0xFF050609)))).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("LUMORA", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.5.sp)
                    Text("CREATIVE CAMERA", color = Color(0xFFE7C477), fontSize = 9.sp, letterSpacing = 2.8.sp)
                }
                Surface(color = Color(0xFF1B1E27), shape = CircleShape, border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF303440))) {
                    IconButton(onClick = { showGrid = !showGrid }) {
                        Icon(Icons.Default.GridOn, contentDescription = "Grid", tint = if (showGrid) Color(0xFFE7C477) else Color.White)
                    }
                }
                Spacer(Modifier.width(8.dp))
                Surface(color = Color(0xFF1B1E27), shape = CircleShape, border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF303440))) {
                    IconButton(onClick = { showSettings = !showSettings }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = if (showSettings) Color(0xFFE7C477) else Color.White)
                    }
                }
            }

            Box(
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                    .shadow(18.dp, RoundedCornerShape(28.dp)).border(1.dp, Color(0xFF343945), RoundedCornerShape(28.dp))
                    .pointerInput(camera, maxZoom) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            val next = (zoom * zoomChange).coerceIn(1f, maxZoom.coerceAtLeast(1f))
                            zoom = next
                            camera?.cameraControl?.setZoomRatio(next)
                        }
                    }
                    .pointerInput(camera) {
                        detectTapGestures { point ->
                            val view = previewView ?: return@detectTapGestures
                            val factory = view.meteringPointFactory
                            val meteringPoint = factory.createPoint(point.x, point.y)
                            val action = FocusMeteringAction.Builder(meteringPoint, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                .setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                            camera?.cameraControl?.startFocusAndMetering(action)
                        }
                    }
            ) {
                if (hasPermission) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize().drawWithContent {
                            drawContent()
                            drawRect(lookOverlay(selectedLook.key))
                        },
                        factory = { ctx -> PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }.also { previewView = it } }
                    )
                    if (showGrid) {
                        Canvas(Modifier.fillMaxSize()) {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(7f, 8f), 0f)
                            for (i in 1..2) {
                                val x = size.width * i / 3f
                                val y = size.height * i / 3f
                                drawLine(Color.White.copy(alpha = 0.48f), Offset(x, 0f), Offset(x, size.height), 1f, pathEffect = dash)
                                drawLine(Color.White.copy(alpha = 0.48f), Offset(0f, y), Offset(size.width, y), 1f, pathEffect = dash)
                            }
                        }
                    }
                    Surface(Modifier.align(Alignment.TopStart).padding(12.dp), color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(18.dp)) {
                        Text(if (lensFacing == CameraSelector.LENS_FACING_BACK) "● REAR" else "● FRONT", color = Color.White, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                    }
                    Surface(Modifier.align(Alignment.TopEnd).padding(12.dp), color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(18.dp)) {
                        Text(String.format("%.1fx", zoom), color = Color(0xFFFFD98A), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                    }
                    Surface(Modifier.align(Alignment.BottomCenter).padding(10.dp).fillMaxWidth(), color = Color.Black.copy(alpha = 0.58f), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(11.dp)) {
                            Text(selectedTemplate.name.uppercase(), color = Color(0xFFE5C783), fontSize = 9.sp, letterSpacing = 2.sp)
                            Text(selectedTemplate.hint, color = Color.White, fontSize = 10.sp, lineHeight = 15.sp)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().background(Color(0xFF15171D)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("يلزم السماح باستخدام الكاميرا", color = Color.White)
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("منح الإذن") }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.Center) {
                FilterChip(selected = !videoMode, onClick = { if (!isRecording) videoMode = false }, label = { Text("PHOTO", letterSpacing = 1.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF3A3020), selectedLabelColor = Color(0xFFFFD98A), containerColor = Color(0xFF171B23), labelColor = Color(0xFFB8BBC4)), border = FilterChipDefaults.filterChipBorder(enabled = true, selected = !videoMode, borderColor = Color(0xFF343A46), selectedBorderColor = Color(0xFFE7C477)))
                Spacer(Modifier.width(10.dp))
                FilterChip(selected = videoMode, onClick = { if (!isRecording) videoMode = true }, label = { Text("VIDEO", letterSpacing = 1.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF3A3020), selectedLabelColor = Color(0xFFFFD98A), containerColor = Color(0xFF171B23), labelColor = Color(0xFFB8BBC4)), border = FilterChipDefaults.filterChipBorder(enabled = true, selected = videoMode, borderColor = Color(0xFF343A46), selectedBorderColor = Color(0xFFE7C477)))
            }

            Row(Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("LIVE LOOKS", color = Color(0xFFAEB3BE), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp, modifier = Modifier.weight(1f))
                Text(selectedLook.name, color = Color(0xFFD9B66F), fontSize = 10.sp)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                looks.forEach { look ->
                    val selected = selectedLook == look
                    Surface(
                        color = if (selected) Color(0xFF332B1D) else Color(0xFF171B23),
                        shape = RoundedCornerShape(15.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Color(0xFFD9B66F) else Color(0xFF292B32)),
                        modifier = Modifier.clickable { selectedLook = look }
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(look.name, color = if (selected) Color(0xFFFFD98A) else Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            Text(look.subtitle, color = Color(0xFF999AA2), fontSize = 8.sp)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("SHOOTING RECIPES", color = Color(0xFFAEB3BE), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.7.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { showTemplates = !showTemplates }) { Text(if (showTemplates) "إخفاء" else "عرض", color = Color(0xFFD9B66F), fontSize = 9.sp) }
            }
            AnimatedVisibility(showTemplates) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    templates.forEach { item ->
                        Surface(
                            color = if (selectedTemplate == item) Color(0xFF282318) else Color(0xFF15171D),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (selectedTemplate == item) Color(0xFFD9B66F) else Color(0xFF292B32)),
                            modifier = Modifier.clickable { selectedTemplate = item }
                        ) {
                            Text(item.name, color = Color.White, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
                        }
                    }
                }
            }

            AnimatedVisibility(showPro) {
                Column(Modifier.fillMaxWidth().padding(top = 7.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF17191F)).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("PRO CONTROLS", color = Color(0xFFD9B66F), fontSize = 10.sp, modifier = Modifier.weight(1f))
                        Text(if (manualCaps.supported) "MANUAL SENSOR" else "DEVICE LIMITED", color = Color(0xFF9B9BA2), fontSize = 8.sp)
                    }
                    if (manualCaps.supported) {
                        Text("ISO  $iso", color = Color.White, fontSize = 10.sp)
                        Slider(value = iso.toFloat(), onValueChange = { iso = it.toInt(); applyManualSettings() }, valueRange = manualCaps.isoMin.toFloat()..manualCaps.isoMax.toFloat())
                        Text("SHUTTER  ${String.format("%.1f", shutterMs)} ms", color = Color.White, fontSize = 10.sp)
                        val minMs = (manualCaps.exposureMinNs / 1_000_000f).coerceAtLeast(0.1f)
                        val maxMs = (manualCaps.exposureMaxNs / 1_000_000f).coerceAtLeast(minMs + 0.1f)
                        Slider(value = shutterMs.coerceIn(minMs, maxMs), onValueChange = { shutterMs = it; applyManualSettings() }, valueRange = minMs..maxMs)
                        if (manualCaps.minFocusDiopters > 0f) {
                            Text("MANUAL FOCUS  ${String.format("%.2f", focusDistance)}", color = Color.White, fontSize = 10.sp)
                            Slider(value = focusDistance.coerceIn(0f, manualCaps.minFocusDiopters), onValueChange = { focusDistance = it; applyManualSettings() }, valueRange = 0f..manualCaps.minFocusDiopters)
                        } else {
                            Text("التركيز اليدوي غير متاح في هذه العدسة.", color = Color(0xFFAAAAAA), fontSize = 9.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (manualActive) "Manual exposure active" else "Auto exposure active", color = Color(0xFFAAAAAA), fontSize = 9.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { applyManualSettings(!manualActive) }) { Text(if (manualActive) "AUTO" else "MANUAL", color = Color(0xFFD9B66F)) }
                        }
                    } else {
                        Text("هذا الهاتف/العدسة لا يعلن دعم التحكم اليدوي الكامل عبر Camera2. ستبقى أدوات التعريض والتقريب التلقائي متاحة.", color = Color(0xFFBBBBBB), fontSize = 10.sp, lineHeight = 15.sp)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Exposure compensation  ${exposure.toInt()}", color = Color.White, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    }
                    if (exposureMax > exposureMin) Slider(value = exposure.coerceIn(exposureMin.toFloat(), exposureMax.toFloat()), onValueChange = {
                        exposure = it
                        camera?.cameraControl?.setExposureCompensationIndex(it.toInt())
                    }, valueRange = exposureMin.toFloat()..exposureMax.toFloat())
                    Text("Zoom  ${String.format("%.1f", zoom)}x", color = Color.White, fontSize = 10.sp)
                    Slider(value = zoom.coerceIn(1f, maxZoom.coerceAtLeast(1.01f)), onValueChange = {
                        zoom = it
                        camera?.cameraControl?.setZoomRatio(it)
                    }, valueRange = 1f..maxZoom.coerceAtLeast(1.01f))
                }
            }

            AnimatedVisibility(showSettings) {
                Column(Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF17191F)).padding(12.dp)) {
                    Text("CAMERA SETTINGS", color = Color(0xFFD9B66F), fontSize = 10.sp)
                    Text("جودة الصور: أعلى جودة متاحة من CameraX. جودة الفيديو: أعلى جودة يعلنها الجهاز مع الرجوع تلقائيًا إلى جودة أقل عند الحاجة.", color = Color(0xFFBBBBBB), fontSize = 9.sp, lineHeight = 14.sp)
                    Text("المعاينة: اضغط على الهدف للتركيز، واسحب بإصبعين للتقريب. تسجيل الفيديو حاليًا دون صوت لتجنب طلب صلاحية الميكروفون.", color = Color(0xFFBBBBBB), fontSize = 9.sp, lineHeight = 14.sp)
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { galleryLauncher.launch("image/*") }) { Icon(Icons.Default.PhotoLibrary, contentDescription = "Gallery", tint = Color.White) }
                IconButton(onClick = { if (!isRecording) lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK }) {
                    Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Switch camera", tint = Color.White)
                }
                Box(Modifier.size(70.dp).shadow(12.dp, CircleShape).clip(CircleShape).background(if (isRecording) Color(0xFFB83232) else Color(0xFFE7C477)).padding(5.dp), contentAlignment = Alignment.Center) {
                    Button(
                        onClick = {
                            if (videoMode) {
                                if (recording != null) {
                                    recording?.stop()
                                    recording = null
                                } else {
                                    val video = videoCapture
                                    if (video == null) {
                                        Toast.makeText(context, "الفيديو غير جاهز", Toast.LENGTH_SHORT).show()
                                    } else {
                                        val values = ContentValues().apply {
                                            put(MediaStore.Video.Media.DISPLAY_NAME, "LUMORA_VIDEO_${System.currentTimeMillis()}.mp4")
                                            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumoraAI")
                                        }
                                        val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                                            .setContentValues(values).build()
                                        recording = video.output.prepareRecording(context, output)
                                            .start(ContextCompat.getMainExecutor(context)) { event ->
                                                when (event) {
                                                    is VideoRecordEvent.Start -> isRecording = true
                                                    is VideoRecordEvent.Finalize -> {
                                                        isRecording = false
                                                        recording = null
                                                        Toast.makeText(context, if (event.hasError()) "تعذر حفظ الفيديو" else "تم حفظ الفيديو في Movies/LumoraAI", Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                    }
                                }
                            } else {
                                val capture = imageCapture
                                if (capture == null || busy) {
                                    Toast.makeText(context, "الكاميرا غير جاهزة بعد", Toast.LENGTH_SHORT).show()
                                } else {
                                    busy = true
                                    val temp = File(context.cacheDir, "lumora_${System.currentTimeMillis()}.jpg")
                                    val output = ImageCapture.OutputFileOptions.Builder(temp).build()
                                    capture.takePicture(output, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                            scope.launch {
                                                val saved = withContext(Dispatchers.IO) { saveFilteredPhoto(context, temp, selectedLook.key) }
                                                temp.delete()
                                                busy = false
                                                Toast.makeText(context, if (saved != null) "تم حفظ الصورة مع الفلتر في Pictures/LumoraAI" else "تعذر حفظ الصورة", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                        override fun onError(exception: ImageCaptureException) {
                                            busy = false
                                            temp.delete()
                                            Toast.makeText(context, "فشل التقاط الصورة: ${exception.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    })
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize().border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape), shape = CircleShape, contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFF8E8)), enabled = !busy
                    ) { if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.Black) }
                }
                IconButton(onClick = { showPro = !showPro }) { Icon(Icons.Default.Tune, contentDescription = "Pro controls", tint = if (showPro) Color(0xFFD9B66F) else Color.White) }
            }
            Text(if (isRecording) "● RECORDING" else "LUMORA AI  •  0.6.0 BETA", color = if (isRecording) Color(0xFFFF6666) else Color(0xFF696B73), fontSize = 8.sp, letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 5.dp))
        }
    }
}

private fun colorMatrixFor(key: String): FloatArray = when (key) {
    "noir" -> floatArrayOf(
        0.33f, 0.59f, 0.11f, 0f, 0f,
        0.33f, 0.59f, 0.11f, 0f, 0f,
        0.33f, 0.59f, 0.11f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
    "golden" -> floatArrayOf(
        1.08f, 0f, 0f, 0f, 12f,
        0f, 1.02f, 0f, 0f, 5f,
        0f, 0f, 0.88f, 0f, -7f,
        0f, 0f, 0f, 1f, 0f
    )
    "vivid" -> floatArrayOf(
        1.25f, -0.10f, -0.10f, 0f, 0f,
        -0.08f, 1.20f, -0.08f, 0f, 0f,
        -0.08f, -0.08f, 1.25f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
    "cinematic" -> floatArrayOf(
        0.92f, 0.02f, 0f, 0f, 2f,
        0f, 1.02f, 0.02f, 0f, 2f,
        0.02f, 0.04f, 1.12f, 0f, 6f,
        0f, 0f, 0f, 1f, 0f
    )
    "matte" -> floatArrayOf(
        0.90f, 0.03f, 0.02f, 0f, 16f,
        0.03f, 0.90f, 0.02f, 0f, 16f,
        0.02f, 0.03f, 0.90f, 0f, 16f,
        0f, 0f, 0f, 1f, 0f
    )
    else -> floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
}

 
private fun saveFilteredPhoto(context: Context, source: File, filter: String): Uri? {
    val original = BitmapFactory.decodeFile(source.absolutePath) ?: return null
    val output = Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(AndroidColorMatrix(colorMatrixFor(filter)))
    }
    canvas.drawBitmap(original, 0f, 0f, paint)
    original.recycle()
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "LUMORA_${System.currentTimeMillis()}.jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LumoraAI")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: run {
        output.recycle()
        return null
    }
    return try {
        context.contentResolver.openOutputStream(uri)?.use { it -> output.compress(Bitmap.CompressFormat.JPEG, 96, it) }
        output.recycle()
        uri
    } catch (_: Exception) {
        output.recycle()
        context.contentResolver.delete(uri, null, null)
        null
    }
}

private fun lookOverlay(key: String): Color = when (key) {
    "golden" -> Color(0x33FFB347)
    "noir" -> Color(0x1F202020)
    "vivid" -> Color(0x12FF3355)
    "cinematic" -> Color(0x26305A70)
    "matte" -> Color(0x1FE5D5B8)
    else -> Color.Transparent
}
