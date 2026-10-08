package com.example.isekiparcom.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.nativeCanvas

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraCaptureScreenShaft(
    onPhotoCaptured: (File) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = context as androidx.activity.ComponentActivity

    val imageCapture = remember { ImageCapture.Builder().build() }
    val previewView = remember { PreviewView(context) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED
        )
    }
    var isFlashlightOn by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var zoomScale by remember { mutableStateOf(1f) }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            activity.requestPermissions(arrayOf(Manifest.permission.CAMERA), 1001)
            delay(300)
            hasCameraPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        }
    }

    LaunchedEffect(hasCameraPermission) {
        if (!hasCameraPermission) return@LaunchedEffect
        try {
            val cameraProvider = ProcessCameraProvider.getInstance(context).get()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            cameraProvider.unbindAll()
            camera = cameraProvider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            
            val cameraInfo = camera?.cameraInfo
            if (cameraInfo?.hasFlashUnit() == true) {
                camera?.cameraControl?.enableTorch(false)
                isFlashlightOn = false
            }
            val zoomState = cameraInfo?.zoomState?.value
            if (zoomState != null) {
                zoomScale = zoomState.linearZoom
            }
        } catch (e: Exception) {
            Log.e("CameraX", "❌ Gagal bind kamera", e)
        }
    }

    LaunchedEffect(camera) {
        camera?.let { cam ->
            // Tunggu sebentar hingga preview view me-render ukurannya
            delay(500)
            
            // Set otomatis zoom. Linear zoom 0.0 - 1.0. 
            // setZoomRatio lebih eksplisit, misal 2.0f berarti 2x zoom
            val targetZoomRatio = 2.5f
            val cameraInfo = cam.cameraInfo
            val zoomState = cameraInfo.zoomState.value
            if (zoomState != null) {
                val minZoom = zoomState.minZoomRatio
                val maxZoom = zoomState.maxZoomRatio
                val clampedZoom = targetZoomRatio.coerceIn(minZoom, maxZoom)
                cam.cameraControl.setZoomRatio(clampedZoom)
                // Memperbarui zoomScale ke rentang linear untuk pinch-to-zoom jika dibutuhkan
                zoomScale = (clampedZoom - minZoom) / (maxZoom - minZoom)
            }

            // Set otomatis fokus ke tengah
            val w = previewView.width.toFloat()
            val h = previewView.height.toFloat()
            if (w > 0 && h > 0) {
                val factory = previewView.meteringPointFactory
                val point = factory.createPoint(w / 2f, h / 2f)
                val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF).build()
                cam.cameraControl.startFocusAndMetering(action)
            }
        }
    }

    fun toggleFlashlight() {
        val cameraInfo = camera?.cameraInfo ?: return
        if (!cameraInfo.hasFlashUnit()) return
        isFlashlightOn = !isFlashlightOn
        camera?.cameraControl?.enableTorch(isFlashlightOn)
    }

    fun autoFocus(tapX: Float, tapY: Float) {
        camera?.cameraControl?.let { control ->
            val factory = previewView.meteringPointFactory
            val point = factory.createPoint(tapX, tapY)
            val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF).build()
            control.startFocusAndMetering(action)
        }
    }

    if (!hasCameraPermission) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Izin kamera belum diberikan.")
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Paskan Garis di Kotak", color = MaterialTheme.colorScheme.onPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Kembali") }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.primary),
                actions = {
                    IconButton(onClick = { toggleFlashlight() }) {
                        Icon(
                            imageVector = if (isFlashlightOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = "Flash",
                            tint = if (isFlashlightOn) Color.Yellow else Color.White
                        )
                    }
                }
            )
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            AndroidView(
                factory = { previewView },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { offset ->
                                autoFocus(offset.x, offset.y)
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            val currentZoomRatio = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1f
                            val minZoom = camera?.cameraInfo?.zoomState?.value?.minZoomRatio ?: 1f
                            val maxZoom = camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 10f
                            val newZoomRatio = (currentZoomRatio * zoom).coerceIn(minZoom, maxZoom)
                            camera?.cameraControl?.setZoomRatio(newZoomRatio)
                        }
                    }
            )

            // OVERLAY TEMPLATE KOTAK
            Canvas(modifier = Modifier.fillMaxSize()) {
                val canvasWidth = size.width
                val canvasHeight = size.height
                
                val rectWidth = canvasWidth * 0.6f
                val rectHeight = canvasWidth * 0.6f
                
                val left = (canvasWidth - rectWidth) / 2
                val top = (canvasHeight - rectHeight) / 2
                
                with(drawContext.canvas.nativeCanvas) {
                    val checkPoint = saveLayer(null, null)
                    drawRect(Color.Black.copy(alpha = 0.5f), size = Size(canvasWidth, canvasHeight))
                    
                    drawRoundRect(
                        color = Color.Transparent,
                        topLeft = Offset(left, top),
                        size = Size(rectWidth, rectHeight),
                        cornerRadius = CornerRadius(16f, 16f),
                        blendMode = BlendMode.Clear
                    )
                    
                    restoreToCount(checkPoint)
                }
                
                drawRoundRect(
                    color = Color.Cyan,
                    topLeft = Offset(left, top),
                    size = Size(rectWidth, rectHeight),
                    cornerRadius = CornerRadius(16f, 16f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f)
                )
            }
            
            Text(
                "Posisikan ujung Shaft dan area garis ulir\ntepat di dalam kotak biru ini",
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 100.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
            )

            if (isLoading) {
                Box(modifier = Modifier.fillMaxSize().background(Color(0x88000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }

            Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(24.dp)) {
                Button(
                    onClick = {
                        isLoading = true
                        val file = File(context.cacheDir, "photo_${System.currentTimeMillis()}.jpg")
                        val options = ImageCapture.OutputFileOptions.Builder(file).build()

                        imageCapture.takePicture(
                            options,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                    try {
                                        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                                        val matrix = Matrix()
                                        if (bitmap.width > bitmap.height) {
                                            matrix.postRotate(90f)
                                        }
                                        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                                        
                                        val cropSize = (rotated.width * 0.6f).toInt()
                                        val cropX = (rotated.width - cropSize) / 2
                                        val cropY = (rotated.height - cropSize) / 2
                                        
                                        val croppedBitmap = Bitmap.createBitmap(rotated, cropX, cropY, cropSize, cropSize)
                                        
                                        val out = FileOutputStream(file)
                                        croppedBitmap.compress(Bitmap.CompressFormat.JPEG, 100, out)
                                        out.flush()
                                        out.close()
                                    } catch (e: Exception) {
                                        Log.e("CameraCapture", "Crop error", e)
                                    }
                                    
                                    isLoading = false
                                    onPhotoCaptured(file)
                                    onBack()
                                }
                                override fun onError(exception: ImageCaptureException) {
                                    isLoading = false
                                    onBack()
                                }
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(60.dp)
                ) {
                    Text("AMBIL FOTO", color = Color.White)
                }
            }
        }
    }
}
