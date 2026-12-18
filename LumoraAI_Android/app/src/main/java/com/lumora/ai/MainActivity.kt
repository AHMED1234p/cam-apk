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
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lumora.ai.camera.Camera2Manager
import com.lumora.ai.camera.CameraCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private val Ink = Color(0xFF080B10)
private val Panel = Color(0xFF151B22)
private val PanelRaised = Color(0xFF202832)
private val Mint = Color(0xFF8FE3CD)
private val SoftWhite = Color(0xFFF2F6F5)
private val Muted = Color(0xFF9AA8AB)

private data class PhotoLook(val name: String, val subtitle: String, val key: String)
private val photoLooks = listOf(
    PhotoLook("Natural", "طبيعي", "natural"),
    PhotoLook("Warm", "دافئ", "warm"),
    PhotoLook("Mono", "أحادي", "mono"),
    PhotoLook("Vivid", "حيوي", "vivid"),
    PhotoLook("Film", "سينمائي", "film"),
    PhotoLook("Soft", "ناعم", "soft")
)

private data class ShootRecipe(val name: String, val hint: String, val mode: String)
private val shootRecipes = listOf(
    ShootRecipe("Portrait", "ضع العينين قرب خط الثلث العلوي واترك مساحة باتجاه النظر.", "PORTRAIT"),
    ShootRecipe("Street", "راقب الخطوط القيادية وانتظر لحظة واضحة داخل الإطار.", "PHOTO"),
    ShootRecipe("Landscape", "وازن الأفق على أحد خطوط الثلث وحافظ على تفاصيل السماء.", "PHOTO"),
    ShootRecipe("Architecture", "حافظ على استقامة الخطوط وابحث عن التماثل.", "PHOTO"),
    ShootRecipe("Golden Hour", "استفد من الضوء الجانبي وراقب المناطق شديدة السطوع.", "PHOTO"),
    ShootRecipe("Night", "ثبّت الهاتف وقلّل حركة المشهد قبل الالتقاط.", "NIGHT")
)

private enum class CameraPanel { QUICK, TOOLS, RECIPES, LOOKS }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 11, 16)
        window.navigationBarColor = android.graphics.Color.rgb(8, 11, 16)
        setContent { LumoraCameraApp() }
    }
}

@OptIn(ExperimentalCamera2Interop::class, ExperimentalMaterial3Api::class)
@Composable
private fun LumoraCameraApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var videoMode by remember { mutableStateOf(false) }

    var showGrid by remember { mutableStateOf(true) }
    var flashEnabled by remember { mutableStateOf(false) }
    var selectedLook by remember { mutableStateOf(photoLooks.first()) }
    var selectedRecipe by remember { mutableStateOf(shootRecipes[1]) }
    var panel by remember { mutableStateOf<CameraPanel?>(null) }

    var zoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(4f) }
    var exposure by remember { mutableFloatStateOf(0f) }
    var exposureMin by remember { mutableIntStateOf(-2) }
    var exposureMax by remember { mutableIntStateOf(2) }
    var capabilities by remember { mutableStateOf<CameraCapabilities?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (!granted) {
            Toast.makeText(context, "يلزم إذن الكاميرا لتشغيل LUMORA.", Toast.LENGTH_LONG).show()
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/*")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(intent) }
                .onFailure {
                    Toast.makeText(context, "تعذر فتح الصورة.", Toast.LENGTH_SHORT).show()
                }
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

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(view.surfaceProvider)
                    }
                    val photo = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    val recorderBuilder = Recorder.Builder()
                        .setQualitySelector(
                            QualitySelector.from(
                                Quality.HIGHEST,
                                FallbackStrategy.higherQualityOrLowerThan(Quality.SD)
                            )
                        )
                        .build()
                    val video = VideoCapture.withOutput(recorderBuilder)
                    val selector = CameraSelector.Builder()
                        .requireLensFacing(lensFacing)
                        .build()

                    var activeVideo: VideoCapture<Recorder>? = null
                    val boundCamera = try {
                        provider.bindToLifecycle(
                            lifecycleOwner, selector, preview, photo, video
                        ).also { activeVideo = video }
                    } catch (_: Exception) {
                        provider.bindToLifecycle(lifecycleOwner, selector, preview, photo)
                    }

                    camera = boundCamera
                    imageCapture = photo
                    videoCapture = activeVideo

                    val exposureRange =
                        boundCamera.cameraInfo.exposureState.exposureCompensationRange
                    exposureMin = exposureRange.lower
                    exposureMax = exposureRange.upper
                    exposure = boundCamera.cameraInfo.exposureState
                        .exposureCompensationIndex.toFloat()

                    val zoomState = boundCamera.cameraInfo.zoomState.value
                    maxZoom = zoomState?.maxZoomRatio ?: 4f
                    zoom = zoomState?.zoomRatio ?: 1f

                    val facing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                        android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
                    } else {
                        android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT
                    }
                    capabilities = Camera2Manager(context).inspect(facing)
                }.onFailure {
                    Toast.makeText(
                        context,
                        "تعذر تشغيل الكاميرا: " + (it.localizedMessage ?: "خطأ غير معروف"),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }, ContextCompat.getMainExecutor(context))
        }
    }

    fun updateZoom(value: Float) {
        val safe = value.coerceIn(1f, maxZoom.coerceAtLeast(1f))
        zoom = safe
        camera?.cameraControl?.setZoomRatio(safe)
    }

    fun takePhoto() {
        val capture = imageCapture
        if (capture == null || busy) {
            Toast.makeText(context, "الكاميرا غير جاهزة بعد.", Toast.LENGTH_SHORT).show()
            return
        }
        busy = true
        capture.flashMode = if (flashEnabled) {
            ImageCapture.FLASH_MODE_ON
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
        val temporary = File(context.cacheDir, "lumora_" + System.currentTimeMillis() + ".jpg")
        val options = ImageCapture.OutputFileOptions.Builder(temporary).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            saveFilteredPhoto(context, temporary, selectedLook.key)
                        }
                        temporary.delete()
                        busy = false
                        Toast.makeText(
                            context,
                            if (saved != null) "تم حفظ الصورة في Pictures/LumoraAI"
                            else "تعذر حفظ الصورة.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    temporary.delete()
                    busy = false
                    Toast.makeText(
                        context,
                        "فشل التقاط الصورة: " + exception.message,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    fun toggleRecording() {
        if (recording != null) {
            recording?.stop()
            return
        }
        val video = videoCapture
        if (video == null) {
            Toast.makeText(context, "تسجيل الفيديو غير متاح في جلسة الكاميرا الحالية.", Toast.LENGTH_LONG).show()
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "LUMORA_" + System.currentTimeMillis() + ".mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumoraAI")
            }
        }
        val output = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()

        recording = video.output.prepareRecording(context, output)
            .start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> isRecording = true
                    is VideoRecordEvent.Finalize -> {
                        isRecording = false
                        recording = null
                        Toast.makeText(
                            context,
                            if (event.hasError()) "تعذر حفظ الفيديو."
                            else "تم حفظ الفيديو في Movies/LumoraAI.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Mint,
            onPrimary = Ink,
            secondary = Color(0xFF9FC8C0),
            background = Ink,
            surface = Panel,
            onSurface = SoftWhite
        )
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF121A20), Ink, Color(0xFF05070A))
                    )
                )
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().height(56.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "LUMORA",
                            color = SoftWhite,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 3.sp
                        )
                        Text(
                            "COMPUTATIONAL CAMERA  •  0.8.0",
                            color = Mint.copy(alpha = 0.82f),
                            fontSize = 8.sp,
                            letterSpacing = 1.4.sp
                        )
                    }
                    RoundToolButton(
                        icon = { Icon(Icons.Default.GridOn, null) },
                        selected = showGrid,
                        onClick = { showGrid = !showGrid }
                    )
                    Spacer(Modifier.width(7.dp))
                    RoundToolButton(
                        icon = { Icon(Icons.Default.Tune, null) },
                        onClick = { panel = CameraPanel.TOOLS }
                    )
                    Spacer(Modifier.width(7.dp))
                    RoundToolButton(
                        icon = { Icon(Icons.Default.MoreHoriz, null) },
                        onClick = { panel = CameraPanel.QUICK }
                    )
                }

                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 10.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color(0xFF10161B))
                        .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(28.dp))
                        .pointerInput(camera, maxZoom) {
                            detectTransformGestures { _, _, zoomChange, _ ->
                                updateZoom(zoom * zoomChange)
                            }
                        }
                        .pointerInput(camera) {
                            detectTapGestures { point ->
                                val view = previewView ?: return@detectTapGestures
                                val meteringPoint = view.meteringPointFactory.createPoint(
                                    point.x, point.y
                                )
                                val action = FocusMeteringAction.Builder(
                                    meteringPoint,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                                camera?.cameraControl?.startFocusAndMetering(action)
                            }
                        }
                ) {
                    if (hasPermission) {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithContent {
                                    drawContent()
                                    drawRect(lookOverlay(selectedLook.key))
                                },
                            factory = { viewContext ->
                                PreviewView(viewContext).apply {
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                }.also { previewView = it }
                            }
                        )
                        if (showGrid) {
                            Canvas(Modifier.fillMaxSize()) {
                                for (i in 1..2) {
                                    val x = size.width * i / 3f
                                    val y = size.height * i / 3f
                                    drawLine(
                                        Color.White.copy(alpha = 0.28f),
                                        Offset(x, 0f), Offset(x, size.height), 1f
                                    )
                                    drawLine(
                                        Color.White.copy(alpha = 0.28f),
                                        Offset(0f, y), Offset(size.width, y), 1f
                                    )
                                }
                            }
                        }
                        PreviewPill(
                            text = if (lensFacing == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT",
                            modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                        )
                        PreviewPill(
                            text = String.format("%.1f", zoom) + "×",
                            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                            accent = true
                        )
                        if (busy || isRecording) {
                            PreviewPill(
                                text = if (isRecording) "● REC" else "PROCESSING",
                                modifier = Modifier.align(Alignment.BottomCenter).padding(14.dp),
                                accent = true
                            )
                        }
                    } else {
                        Column(
                            Modifier.fillMaxSize().background(Color(0xFF10161B)),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("اسمح باستخدام الكاميرا للبدء", color = SoftWhite)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            }) { Text("منح الإذن") }
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("SHOOTING MODE", color = Muted, fontSize = 9.sp, letterSpacing = 1.6.sp)
                    Text(selectedRecipe.name.uppercase(), color = Mint, fontSize = 9.sp, letterSpacing = 1.sp)
                }

                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModeChip("NIGHT", selectedRecipe.mode == "NIGHT") {
                        selectedRecipe = shootRecipes.last()
                        videoMode = false
                        Toast.makeText(context, "Night حاليًا قالب إرشادي؛ دمج الإطارات الليلي قيد التطوير.", Toast.LENGTH_SHORT).show()
                    }
                    ModeChip("PORTRAIT", selectedRecipe.mode == "PORTRAIT") {
                        selectedRecipe = shootRecipes.first()
                        videoMode = false
                        Toast.makeText(context, "Portrait حاليًا قالب تكوين؛ عزل العمق لم يُفعّل بعد.", Toast.LENGTH_SHORT).show()
                    }
                    ModeChip("PHOTO", !videoMode && selectedRecipe.mode != "NIGHT" && selectedRecipe.mode != "PORTRAIT") {
                        selectedRecipe = shootRecipes[1]
                        videoMode = false
                    }
                    ModeChip("VIDEO", videoMode) { videoMode = true }
                    ModeChip("RECIPES", false) { panel = CameraPanel.RECIPES }
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (videoMode) "VIDEO CAPTURE" else "PHOTO LOOK",
                            color = SoftWhite,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.2.sp
                        )
                        Text(
                            if (videoMode) "High quality • silent recording"
                            else selectedLook.name + " • " + selectedLook.subtitle,
                            color = Muted,
                            fontSize = 9.sp
                        )
                    }
                    TextButton(
                        onClick = { panel = CameraPanel.LOOKS },
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) { Text("LOOKS", color = Mint, fontSize = 10.sp, letterSpacing = 1.sp) }
                    TextButton(
                        onClick = { panel = CameraPanel.RECIPES },
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) { Text("RECIPES", color = Mint, fontSize = 10.sp, letterSpacing = 1.sp) }
                }

                Row(
                    Modifier.fillMaxWidth().height(82.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    RoundToolButton(
                        icon = { Icon(Icons.Default.Image, null) },
                        onClick = { galleryLauncher.launch("image/*") },
                        size = 48.dp
                    )
                    Box(
                        Modifier
                            .size(72.dp)
                            .shadow(12.dp, CircleShape)
                            .clip(CircleShape)
                            .background(if (isRecording) Color(0xFFFF5C68) else Mint)
                            .padding(5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            shape = CircleShape,
                            color = if (isRecording) Color(0xFFFF5C68) else Mint,
                            border = androidx.compose.foundation.BorderStroke(2.dp, Color.White.copy(alpha = 0.92f))
                        ) {
                            IconButton(
                                onClick = {
                                    if (videoMode) toggleRecording() else takePhoto()
                                },
                                enabled = !busy,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(24.dp),
                                        color = Ink,
                                        strokeWidth = 2.dp
                                    )
                                } else if (videoMode && isRecording) {
                                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(Ink))
                                } else {
                                    Icon(
                                        Icons.Default.CameraAlt,
                                        contentDescription = if (videoMode) "Record" else "Capture",
                                        tint = Ink,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                    }
                    RoundToolButton(
                        icon = { Icon(Icons.Default.Cameraswitch, null) },
                        onClick = {
                            if (!isRecording) {
                                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                    CameraSelector.LENS_FACING_FRONT
                                } else CameraSelector.LENS_FACING_BACK
                            }
                        },
                        size = 48.dp
                    )
                }

                Text(
                    if (isRecording) "● RECORDING" else "LUMORA AI  •  EXPERIMENTAL BUILD",
                    color = if (isRecording) Color(0xFFFF7880) else Muted.copy(alpha = 0.65f),
                    fontSize = 8.sp,
                    letterSpacing = 1.7.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 3.dp)
                )
            }

            if (panel != null) {
                ModalBottomSheet(
                    onDismissRequest = { panel = null },
                    containerColor = Panel,
                    contentColor = SoftWhite,
                    dragHandle = { BottomSheetDefaults.DragHandle(color = Muted) }
                ) {
                    when (panel) {
                        CameraPanel.QUICK -> QuickPanel(
                            showGrid = showGrid,
                            flashEnabled = flashEnabled,
                            rawSupported = capabilities?.supportsRaw == true,
                            onGridChange = { showGrid = it },
                            onFlashChange = { flashEnabled = it },
                            onOpenTools = { panel = CameraPanel.TOOLS }
                        )
                        CameraPanel.TOOLS -> ToolsPanel(
                            exposure = exposure,
                            exposureMin = exposureMin,
                            exposureMax = exposureMax,
                            zoom = zoom,
                            maxZoom = maxZoom,
                            capabilities = capabilities,
                            onExposure = {
                                exposure = it
                                camera?.cameraControl?.setExposureCompensationIndex(it.roundToInt())
                            },
                            onZoom = { updateZoom(it) }
                        )
                        CameraPanel.RECIPES -> RecipesPanel(
                            selected = selectedRecipe,
                            onSelect = {
                                selectedRecipe = it
                                videoMode = false
                                panel = null
                            }
                        )
                        CameraPanel.LOOKS -> LooksPanel(
                            selected = selectedLook,
                            onSelect = {
                                selectedLook = it
                                panel = null
                            }
                        )
                        null -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundToolButton(
    icon: @Composable () -> Unit,
    selected: Boolean = false,
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 42.dp
) {
    Surface(
        modifier = Modifier.size(size).clickable(onClick = onClick),
        shape = CircleShape,
        color = if (selected) Color(0xFF213A37) else PanelRaised,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) Mint.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.08f)
        )
    ) {
        Box(contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides if (selected) Mint else SoftWhite) {
                icon()
            }
        }
    }
}

@Composable
private fun PreviewPill(text: String, modifier: Modifier = Modifier, accent: Boolean = false) {
    Surface(
        modifier = modifier,
        color = Color.Black.copy(alpha = 0.48f),
        shape = RoundedCornerShape(50),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (accent) Mint.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.12f)
        )
    ) {
        Text(
            text,
            color = if (accent) Mint else SoftWhite,
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            letterSpacing = 0.6.sp
        )
    }
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) Color(0xFF23443F) else Panel,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (selected) Mint.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.08f)
        )
    ) {
        Text(
            label,
            color = if (selected) Mint else Muted,
            fontSize = 9.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            letterSpacing = 0.8.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun QuickPanel(
    showGrid: Boolean,
    flashEnabled: Boolean,
    rawSupported: Boolean,
    onGridChange: (Boolean) -> Unit,
    onFlashChange: (Boolean) -> Unit,
    onOpenTools: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 24.dp)) {
        Text("QUICK SETTINGS", color = Mint, fontSize = 11.sp, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(14.dp))
        SettingRow("Composition grid", "Rule of thirds overlay", showGrid, onGridChange)
        SettingRow("Flash", "Camera flash when available", flashEnabled, onFlashChange)
        SettingRow(
            "RAW / DNG",
            if (rawSupported) "Sensor advertises RAW; DNG export is not enabled yet."
            else "Not advertised by the selected camera.",
            false,
            {},
            enabled = false
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onOpenTools, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Tune, null)
            Spacer(Modifier.width(8.dp))
            Text("Advanced controls")
        }
        Text(
            "HDR+ stacking is not enabled in this build. The native frame-stacking module is a development foundation.",
            color = Muted,
            fontSize = 10.sp,
            lineHeight = 15.sp,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) SoftWhite else Muted, fontSize = 13.sp)
            Text(subtitle, color = Muted, fontSize = 10.sp)
        }
        Switch(checked = checked, onCheckedChange = onChecked, enabled = enabled)
    }
}

@Composable
private fun ToolsPanel(
    exposure: Float,
    exposureMin: Int,
    exposureMax: Int,
    zoom: Float,
    maxZoom: Float,
    capabilities: CameraCapabilities?,
    onExposure: (Float) -> Unit,
    onZoom: (Float) -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 24.dp)) {
        Text("CAMERA CONTROLS", color = Mint, fontSize = 11.sp, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(18.dp))
        Text("Exposure compensation  " + exposure.roundToInt(), color = SoftWhite, fontSize = 12.sp)
        Slider(
            value = exposure.coerceIn(exposureMin.toFloat(), exposureMax.toFloat()),
            onValueChange = onExposure,
            valueRange = exposureMin.toFloat()..exposureMax.coerceAtLeast(exposureMin + 1).toFloat()
        )
        Spacer(Modifier.height(8.dp))
        Text("Zoom  " + String.format("%.1f", zoom) + "×", color = SoftWhite, fontSize = 12.sp)
        Slider(
            value = zoom.coerceIn(1f, maxZoom.coerceAtLeast(1.01f)),
            onValueChange = onZoom,
            valueRange = 1f..maxZoom.coerceAtLeast(1.01f)
        )
        Spacer(Modifier.height(16.dp))
        Text("CAMERA2 CAPABILITIES", color = Mint, fontSize = 10.sp, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            capabilities?.let {
                "Hardware level: " + it.hardwareLevelName +
                    "\nManual sensor: " + if (it.supportsManualSensor) "Supported" else "Unavailable" +
                    "\nRAW sensor: " + if (it.supportsRaw) "Supported" else "Unavailable" +
                    "\nISO range: " + (it.isoRange?.let { range -> range.lower.toString() + "–" + range.upper } ?: "N/A") +
                    "\nExposure time: " + (it.exposureTimeRange?.let { range -> range.lower.toString() + "–" + range.upper + " ns" } ?: "N/A") +
                    "\nMax processed outputs: " + it.maxProcessedOutputs
            } ?: "Camera characteristics are not available yet.",
            color = Muted,
            fontSize = 10.sp,
            lineHeight = 16.sp
        )
        Text(
            "Highlights, shadows and colour temperature will be implemented in the image-processing pipeline; they are not direct Camera2 sliders.",
            color = Muted,
            fontSize = 10.sp,
            lineHeight = 15.sp,
            modifier = Modifier.padding(top = 12.dp)
        )
    }
}

@Composable
private fun RecipesPanel(selected: ShootRecipe, onSelect: (ShootRecipe) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 22.dp)) {
        Text("SHOOTING RECIPES", color = Mint, fontSize = 11.sp, letterSpacing = 1.5.sp)
        Text(
            "قوالب التصوير السابقة، في لوحة منفصلة حتى تبقى شاشة الكاميرا هادئة.",
            color = Muted,
            fontSize = 10.sp,
            modifier = Modifier.padding(top = 5.dp, bottom = 12.dp)
        )
        shootRecipes.forEach { recipe ->
            Surface(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onSelect(recipe) },
                color = if (recipe == selected) Color(0xFF213A37) else PanelRaised,
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (recipe == selected) Mint.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.06f)
                )
            ) {
                Column(Modifier.padding(13.dp)) {
                    Text(
                        recipe.name,
                        color = if (recipe == selected) Mint else SoftWhite,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        recipe.hint,
                        color = Muted,
                        fontSize = 10.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LooksPanel(selected: PhotoLook, onSelect: (PhotoLook) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 22.dp)) {
        Text("PHOTO LOOKS", color = Mint, fontSize = 11.sp, letterSpacing = 1.5.sp)
        Text(
            "معاينة لونية بسيطة قبل الالتقاط؛ المعالجة النهائية تُطبّق عند حفظ JPEG.",
            color = Muted,
            fontSize = 10.sp,
            modifier = Modifier.padding(top = 5.dp, bottom = 12.dp)
        )
        photoLooks.forEach { look ->
            Surface(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onSelect(look) },
                color = if (look == selected) Color(0xFF213A37) else PanelRaised,
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(look.name, color = if (look == selected) Mint else SoftWhite, fontSize = 12.sp)
                        Text(look.subtitle, color = Muted, fontSize = 10.sp)
                    }
                    if (look == selected) Text("SELECTED", color = Mint, fontSize = 9.sp)
                }
            }
        }
    }
}

private fun colorMatrixFor(key: String): FloatArray = when (key) {
    "mono" -> floatArrayOf(
        0.33f, 0.59f, 0.11f, 0f, 0f,
        0.33f, 0.59f, 0.11f, 0f, 0f,
        0.33f, 0.59f, 0.11f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
    "warm" -> floatArrayOf(
        1.07f, 0f, 0f, 0f, 9f,
        0f, 1.02f, 0f, 0f, 3f,
        0f, 0f, 0.91f, 0f, -5f,
        0f, 0f, 0f, 1f, 0f
    )
    "vivid" -> floatArrayOf(
        1.18f, -0.08f, -0.08f, 0f, 0f,
        -0.08f, 1.18f, -0.08f, 0f, 0f,
        -0.08f, -0.08f, 1.18f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
    "film" -> floatArrayOf(
        0.94f, 0.02f, 0f, 0f, 5f,
        0f, 0.98f, 0.02f, 0f, 3f,
        0.02f, 0.04f, 1.05f, 0f, 4f,
        0f, 0f, 0f, 1f, 0f
    )
    "soft" -> floatArrayOf(
        0.93f, 0.03f, 0.02f, 0f, 10f,
        0.03f, 0.93f, 0.02f, 0f, 10f,
        0.02f, 0.03f, 0.93f, 0f, 10f,
        0f, 0f, 0f, 1f, 0f
    )
    else -> floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f
    )
}

private fun lookOverlay(key: String): Color = when (key) {
    "warm" -> Color(0x22FFB86B)
    "mono" -> Color(0x1B777777)
    "vivid" -> Color(0x15FF466C)
    "film" -> Color(0x1B466C69)
    "soft" -> Color(0x16E7D6B8)
    else -> Color.Transparent
}

private fun saveFilteredPhoto(context: Context, source: File, filter: String): Uri? {
    val original = BitmapFactory.decodeFile(source.absolutePath) ?: return null
    val output = Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888)
    return try {
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(AndroidColorMatrix(colorMatrixFor(filter)))
        }
        canvas.drawBitmap(original, 0f, 0f, paint)

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "LUMORA_" + System.currentTimeMillis() + ".jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LumoraAI")
            }
        }
        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ) ?: return null

        val written = context.contentResolver.openOutputStream(uri)?.use {
            output.compress(Bitmap.CompressFormat.JPEG, 96, it)
        } ?: false

        if (written) uri else {
            context.contentResolver.delete(uri, null, null)
            null
        }
    } catch (_: Exception) {
        null
    } finally {
        original.recycle()
        output.recycle()
    }
}
