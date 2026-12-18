package com.lumora.ai

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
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
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

private data class PhotoLook(
    val name: String,
    val subtitle: String,
    val overlay: Color,
    val filter: String
)

private val looks = listOf(
    PhotoLook("Natural", "ألوان واقعية ومتوازنة", Color.Transparent, "natural"),
    PhotoLook("Golden", "دفء وإضاءة ذهبية", Color(0x22FFB34D), "golden"),
    PhotoLook("Noir", "أبيض وأسود بتباين قوي", Color(0x22000000), "noir"),
    PhotoLook("Vivid", "ألوان مشبعة وحيوية", Color(0x11FF4D6D), "vivid"),
    PhotoLook("Cinematic", "طابع سينمائي بارد", Color(0x223B6D91), "cinematic"),
    PhotoLook("Matte", "درجات ناعمة وهادئة", Color(0x18D7C5A2), "matte")
)

private data class ShootTemplate(val name: String, val hint: String, val grid: Boolean) 
private val templates = listOf(
    ShootTemplate("Portrait", "ضع العينين قرب خط الثلث العلوي واترك مساحة باتجاه النظر.", true),
    ShootTemplate("Street", "راقب الخطوط القيادية وانتظر لحظة واضحة داخل الإطار.", true),
    ShootTemplate("Landscape", "وازن الأفق على أحد خطوط الثلث ولا تضعه في المنتصف.", true),
    ShootTemplate("Architecture", "حافظ على استقامة الخطوط وابحث عن التماثل.", true),
    ShootTemplate("Golden Hour", "اجعل الضوء خلفيًّا أو جانبيًّا واستفد من الظلال.", true),
    ShootTemplate("Night", "ثبّت الهاتف جيدًا وقلّل التعريض إذا احترقت الأضواء.", true)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 9, 12)
        window.navigationBarColor = android.graphics.Color.rgb(8, 9, 12)
        setContent { LumoraCamera() }
    }
}

@Composable
private fun LumoraCamera() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var showGrid by remember { mutableStateOf(true) }
    var showControls by remember { mutableStateOf(false) }
    var showTemplates by remember { mutableStateOf(true) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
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

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(intent) }
                .onFailure { Toast.makeText(context, "تعذر فتح الصورة", Toast.LENGTH_SHORT).show() }
        }
    }

    LaunchedEffect(previewView, lensFacing, hasPermission) {
        val view = previewView
        if (view != null && hasPermission) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                runCatching {
                    val provider = future.get()
                    provider.unbindAll()
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                    val boundCamera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                    imageCapture = capture
                    camera = boundCamera
                    exposureMin = boundCamera.cameraInfo.exposureState.exposureCompensationRange.lower
                    exposureMax = boundCamera.cameraInfo.exposureState.exposureCompensationRange.upper
                    exposure = boundCamera.cameraInfo.exposureState.exposureCompensationIndex.toFloat()
                    maxZoom = boundCamera.cameraInfo.zoomState.value?.maxZoomRatio ?: 4f
                    zoom = boundCamera.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                }.onFailure {
                    Toast.makeText(context, "تعذر تشغيل هذه الكاميرا", Toast.LENGTH_SHORT).show()
                }
            }, ContextCompat.getMainExecutor(context))
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFFD9B66F),
            secondary = Color(0xFFB8A078),
            background = Color(0xFF08090C),
            surface = Color(0xFF15171D),
            onSurface = Color(0xFFF5F3EE)
        )
    ) {
        Column(
            Modifier.fillMaxSize().background(Color(0xFF08090C)).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("LUMORA", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                    Text("STUDIO CAMERA", color = Color(0xFFD9B66F), fontSize = 9.sp, letterSpacing = 3.sp)
                }
                Surface(color = Color(0xFF191A1F), shape = RoundedCornerShape(30.dp)) {
                    Text("SPARK 40 PRO+", color = Color(0xFFBDB8AA), fontSize = 9.sp, modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp))
                }
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { showGrid = !showGrid }) {
                    Icon(Icons.Default.GridOn, contentDescription = "Grid", tint = if (showGrid) Color(0xFFD9B66F) else Color.White)
                }
            }

            Box(
                Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .border(1.dp, Color(0xFF292A30), RoundedCornerShape(28.dp))
            ) {
                if (hasPermission) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx -> PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }.also { previewView = it } }
                    )
                    if (selectedLook.overlay != Color.Transparent) {
                        Box(Modifier.fillMaxSize().background(selectedLook.overlay))
                    }
                    if (showGrid) {
                        Canvas(Modifier.fillMaxSize()) {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(7f, 8f), 0f)
                            for (i in 1..2) {
                                val x = size.width * i / 3f
                                val y = size.height * i / 3f
                                drawLine(Color.White.copy(alpha = 0.45f), Offset(x, 0f), Offset(x, size.height), 1f, pathEffect = dash)
                                drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, y), Offset(size.width, y), 1f, pathEffect = dash)
                            }
                        }
                    }
                    Column(Modifier.align(Alignment.TopStart).padding(14.dp)) {
                        Surface(color = Color.Black.copy(alpha = 0.48f), shape = RoundedCornerShape(20.dp)) {
                            Text(if (lensFacing == CameraSelector.LENS_FACING_BACK) "●  REAR CAMERA" else "●  FRONT CAMERA",
                                color = Color.White, fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                        }
                    }
                    Surface(
                        Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth(),
                        color = Color.Black.copy(alpha = 0.58f), shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(selectedTemplate.name.uppercase(), color = Color(0xFFE5C783), fontSize = 10.sp, letterSpacing = 2.sp)
                            Text(selectedTemplate.hint, color = Color.White, fontSize = 11.sp, lineHeight = 16.sp)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().background(Color(0xFF15171D)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("يلزم السماح باستخدام الكاميرا", color = Color.White)
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) { Text("منح الإذن") }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("LOOKS", color = Color(0xFF9B9BA2), fontSize = 10.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                Text(selectedLook.name, color = Color(0xFFD9B66F), fontSize = 11.sp)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                looks.forEach { look ->
                    val selected = selectedLook == look
                    Surface(
                        color = if (selected) Color(0xFF40351F) else Color(0xFF17191F),
                        shape = RoundedCornerShape(13.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Color(0xFFD9B66F) else Color(0xFF292B32)),
                        modifier = Modifier.clickable { selectedLook = look }
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                            Text(look.name, color = if (selected) Color(0xFFFFD98A) else Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            Text(look.subtitle, color = Color(0xFF999AA2), fontSize = 8.sp)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("SHOOTING RECIPES", color = Color(0xFF9B9BA2), fontSize = 10.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { showTemplates = !showTemplates }) { Text(if (showTemplates) "إخفاء" else "عرض", color = Color(0xFFD9B66F), fontSize = 10.sp) }
            }
            AnimatedVisibility(showTemplates) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    templates.forEach { template ->
                        val selected = selectedTemplate == template
                        Surface(
                            color = if (selected) Color(0xFF282318) else Color(0xFF15171D),
                            shape = RoundedCornerShape(11.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (selected) Color(0xFFD9B66F) else Color(0xFF292B32)),
                            modifier = Modifier.clickable { selectedTemplate = template }
                        ) {
                            Text(template.name, color = if (selected) Color(0xFFFFD98A) else Color.White, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
                        }
                    }
                }
            }

            AnimatedVisibility(showControls) {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF17191F)).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.WbSunny, contentDescription = null, tint = Color(0xFFD9B66F))
                        Spacer(Modifier.width(8.dp))
                        Text("Exposure compensation", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(exposure.toInt().toString(), color = Color(0xFFD9B66F), fontSize = 12.sp)
                    }
                    Slider(
                        value = exposure.coerceIn(exposureMin.toFloat(), exposureMax.toFloat()),
                        onValueChange = {
                            exposure = it
                            camera?.cameraControl?.setExposureCompensationIndex(it.toInt())
                        },
                        valueRange = exposureMin.toFloat()..exposureMax.toFloat(),
                        colors = SliderDefaults.colors(thumbColor = Color(0xFFD9B66F), activeTrackColor = Color(0xFFD9B66F))
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Zoom", color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(String.format("%.1fx", zoom), color = Color(0xFFD9B66F), fontSize = 12.sp)
                    }
                    Slider(
                        value = zoom.coerceIn(1f, maxZoom.coerceAtLeast(1.1f)),
                        onValueChange = {
                            zoom = it
                            camera?.cameraControl?.setZoomRatio(it)
                        },
                        valueRange = 1f..maxZoom.coerceAtLeast(1.1f),
                        colors = SliderDefaults.colors(thumbColor = Color(0xFFD9B66F), activeTrackColor = Color(0xFFD9B66F))
                    )
                    Text("ISO وسرعة الغالق والتركيز اليدوي ستظهر فقط إذا أتاحها مستشعر الهاتف عبر Camera2. لا أفعّلها شكليًا دون دعم مؤكد.",
                        color = Color(0xFF9B9BA2), fontSize = 9.sp, lineHeight = 14.sp)
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { galleryLauncher.launch("image/*") }) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = "Gallery", tint = Color.White)
                }
                IconButton(onClick = {
                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                }) {
                    Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Switch camera", tint = Color.White)
                }
                Box(Modifier.size(66.dp).clip(CircleShape).background(Color(0xFFD9B66F)).padding(5.dp), contentAlignment = Alignment.Center) {
                    Button(
                        onClick = {
                            val capture = imageCapture
                            if (capture == null || busy) {
                                Toast.makeText(context, "الكاميرا غير جاهزة بعد", Toast.LENGTH_SHORT).show()
                            } else {
                                busy = true
                                val temp = File(context.cacheDir, "lumora_capture_" + System.currentTimeMillis() + ".jpg")
                                val options = ImageCapture.OutputFileOptions.Builder(temp).build()
                                capture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                        kotlinx.coroutines.MainScope().launch {
                                            val saved = withContext(Dispatchers.IO) { saveFilteredPhoto(context, temp, selectedLook.filter) }
                                            temp.delete()
                                            busy = false
                                            Toast.makeText(context, if (saved != null) "تم حفظ الصورة في Pictures/LumoraAI" else "تعذر حفظ الصورة", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                    override fun onError(exception: ImageCaptureException) {
                                        busy = false
                                        temp.delete()
                                        Toast.makeText(context, "فشل التقاط الصورة", Toast.LENGTH_SHORT).show()
                                    }
                                })
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, disabledContainerColor = Color.LightGray),
                        enabled = !busy
                    ) { if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.Black) }
                }
                IconButton(onClick = { showControls = !showControls }) {
                    Icon(Icons.Default.Tune, contentDescription = "Manual controls", tint = if (showControls) Color(0xFFD9B66F) else Color.White)
                }
            }
            Text("LUMORA AI  •  0.5.0 BETA", color = Color(0xFF696B73), fontSize = 9.sp, letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}

private fun saveFilteredPhoto(context: android.content.Context, source: File, filter: String): Uri? {
    val original = BitmapFactory.decodeFile(source.absolutePath) ?: return null
    val output = Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val matrix = ColorMatrix()
    when (filter) {
        "noir" -> {
            matrix.setSaturation(0f)
            val contrast = ColorMatrix(floatArrayOf(
                1.18f, 0f, 0f, 0f, -18f,
                0f, 1.18f, 0f, 0f, -18f,
                0f, 0f, 1.18f, 0f, -18f,
                0f, 0f, 0f, 1f, 0f
            ))
            matrix.postConcat(contrast)
        }
        "vivid" -> matrix.setSaturation(1.55f)
        "golden" -> matrix.set(floatArrayOf(
            1.08f, 0f, 0f, 0f, 10f,
            0f, 1.02f, 0f, 0f, 4f,
            0f, 0f, 0.88f, 0f, -5f,
            0f, 0f, 0f, 1f, 0f
        ))
        "cinematic" -> matrix.set(floatArrayOf(
            0.92f, 0f, 0f, 0f, 3f,
            0f, 1.02f, 0f, 0f, 2f,
            0f, 0f, 1.12f, 0f, 5f,
            0f, 0f, 0f, 1f, 0f
        ))
        "matte" -> matrix.set(floatArrayOf(
            0.94f, 0f, 0f, 0f, 10f,
            0f, 0.94f, 0f, 0f, 10f,
            0f, 0f, 0.94f, 0f, 10f,
            0f, 0f, 0f, 1f, 0f
        ))
    }
    paint.colorFilter = ColorMatrixColorFilter(matrix)
    canvas.drawBitmap(original, 0f, 0f, paint)
    original.recycle()
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "LUMORA_" + System.currentTimeMillis() + ".jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LumoraAI")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: run {
        output.recycle()
        return null
    }
    return try {
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            output.compress(Bitmap.CompressFormat.JPEG, 95, stream)
        }
        output.recycle()
        uri
    } catch (_: Exception) {
        output.recycle()
        context.contentResolver.delete(uri, null, null)
        null
    }
}
