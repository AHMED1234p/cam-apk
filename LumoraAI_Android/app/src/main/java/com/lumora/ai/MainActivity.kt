package com.lumora.ai

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    var showGrid by remember { mutableStateOf(true) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var selectedLook by remember { mutableStateOf("Natural") }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFFD6B36A),
        background = Color(0xFF090A0D),
        surface = Color(0xFF15171C)
    )) {
        Column(
            modifier = Modifier.fillMaxSize().background(Color(0xFF090A0D)),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("LUMORA", color = Color.White, fontSize = 23.sp, letterSpacing = 4.sp)
                    Text("AI CAMERA", color = Color(0xFFD6B36A), fontSize = 10.sp, letterSpacing = 3.sp)
                }
                IconButton(onClick = { showGrid = !showGrid }) {
                    Icon(Icons.Default.GridOn, contentDescription = "Grid",
                        tint = if (showGrid) Color(0xFFD6B36A) else Color.White)
                }
            }

            Box(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .padding(horizontal = 12.dp).clip(RoundedCornerShape(26.dp))
            ) {
                if (hasPermission) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val view = PreviewView(ctx).apply {
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                            }
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener({
                                val provider = future.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(view.surfaceProvider)
                                }
                                val capture = ImageCapture.Builder()
                                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                    .build()
                                imageCapture = capture
                                try {
                                    provider.unbindAll()
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        capture
                                    )
                                } catch (_: Exception) {
                                    Toast.makeText(ctx, "تعذر تشغيل الكاميرا", Toast.LENGTH_SHORT).show()
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            view
                        }
                    )
                    if (showGrid) {
                        Canvas(Modifier.fillMaxSize()) {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                            for (i in 1..2) {
                                val x = size.width * i / 3f
                                val y = size.height * i / 3f
                                drawLine(Color.White.copy(alpha = 0.55f), Offset(x, 0f),
                                    Offset(x, size.height), 1f, pathEffect = dash)
                                drawLine(Color.White.copy(alpha = 0.55f), Offset(0f, y),
                                    Offset(size.width, y), 1f, pathEffect = dash)
                            }
                        }
                    }
                } else {
                    Column(
                        Modifier.fillMaxSize().background(Color(0xFF15171C)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("اسمح بالوصول إلى الكاميرا للبدء", color = Color.White)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                            Text("منح الإذن")
                        }
                    }
                }
            }

            Text("LOOKS", color = Color(0xFF9A9BA1), fontSize = 10.sp,
                letterSpacing = 3.sp, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("Natural", "Golden", "Noir", "Vivid").forEach { look ->
                    FilterChip(
                        selected = selectedLook == look,
                        onClick = { selectedLook = look },
                        label = { Text(look, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF4A3B20),
                            labelColor = Color.White,
                            selectedLabelColor = Color(0xFFFFD98A)
                        )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    Toast.makeText(context, "تُحفظ الصور في Pictures/LumoraAI", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = "Gallery", tint = Color.White)
                }
                IconButton(onClick = {
                    Toast.makeText(context, "تبديل الكاميرا الأمامية قيد التطوير", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.FlipCameraAndroid, contentDescription = "Flip camera", tint = Color.White)
                }
                IconButton(onClick = {
                    Toast.makeText(context, "التحكم اليدوي قيد التطوير", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(Icons.Default.Tune, contentDescription = "Manual controls", tint = Color.White)
                }
                Box(
                    modifier = Modifier.size(66.dp).clip(CircleShape)
                        .background(Color(0xFFD6B36A)).padding(5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Button(
                        onClick = {
                            val capture = imageCapture
                            if (capture == null) {
                                Toast.makeText(context, "الكاميرا غير جاهزة", Toast.LENGTH_SHORT).show()
                            } else {
                                val values = ContentValues().apply {
                                    put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMORA_${System.currentTimeMillis()}.jpg")
                                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/LumoraAI")
                                    }
                                }
                                val options = ImageCapture.OutputFileOptions.Builder(
                                    context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
                                ).build()
                                capture.takePicture(options, ContextCompat.getMainExecutor(context),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                            Toast.makeText(context, "تم حفظ الصورة في Pictures/LumoraAI", Toast.LENGTH_SHORT).show()
                                        }
                                        override fun onError(exception: ImageCaptureException) {
                                            Toast.makeText(context, "فشل حفظ الصورة", Toast.LENGTH_SHORT).show()
                                        }
                                    })
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White)
                    ) { }
                }
            }
            Text("LUMORA AI • VERSION 0.4", color = Color(0xFF777982),
                fontSize = 9.sp, letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 12.dp))
        }
    }
}
