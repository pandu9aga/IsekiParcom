package com.example.isekiparcom.ui

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.*
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.example.isekiparcom.QrScannerActivity
import com.example.isekiparcom.viewmodel.ShaftGcViewModel
import com.example.isekiparcom.viewmodel.ShaftGcViewModelFactory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShaftGcScreen(navController: NavHostController) {
    val context = LocalContext.current
    val viewModel: ShaftGcViewModel = viewModel(
        factory = ShaftGcViewModelFactory(context)
    )

    var showCamera by remember { mutableStateOf(false) }

    val qrLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val qrContent = result.data?.getStringExtra("qr_result") ?: return@rememberLauncherForActivityResult
            viewModel.handleQrScanned(qrContent)
        }
    }

    if (showCamera) {
        CameraCaptureScreenShaft(
            onPhotoCaptured = { file ->
                showCamera = false
                val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                viewModel.processImage(bitmap)
            },
            onBack = { showCamera = false }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Shaft GC", color = MaterialTheme.colorScheme.onPrimary) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.ArrowBack,
                            contentDescription = "Kembali",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primary)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(16.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Button(
                onClick = { qrLauncher.launch(Intent(context, QrScannerActivity::class.java)) },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Scan QR Kanban")
            }

            Spacer(modifier = Modifier.height(16.dp))

            viewModel.currentQr.value?.let { qr ->
                Text("QR: $qr", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
            }

            viewModel.validationMessage.value?.let { msg ->
                Text(msg, color = if (viewModel.showCaptureButton.value) Color.Green else Color.Red)
                Spacer(modifier = Modifier.height(16.dp))
            }

            viewModel.expectedText.value?.let { expected ->
                Text("Model Plan Target: $expected", color = Color.Blue)
                Spacer(modifier = Modifier.height(16.dp))
            }

            if (viewModel.showCaptureButton.value) {
                Button(
                    onClick = { showCamera = true },
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Buka Kamera & Validasi")
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // =====================================================
            //                   POPUP RESULT
            // =====================================================

            if (viewModel.showResultPopup.value && viewModel.resultStatus.value != null) {
                val status = viewModel.resultStatus.value!!
                val popupColor = if (status == "OK") Color(0xFF4CAF50) else Color(0xFFE53935)

                AlertDialog(
                    onDismissRequest = {}, // Jangan bisa di-dismiss secara manual
                    confirmButton = {},
                    containerColor = popupColor,
                    title = {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp)
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                status,
                                color = Color.White,
                                fontSize = 69.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                )
            }

            // =====================================================
            //                   BADGE BESAR OK / NG
            // =====================================================

            if (viewModel.popupFinished.value && viewModel.resultStatus.value != null) {
                val status = viewModel.resultStatus.value!!
                val color = if (status == "OK") Color(0xFF43A047) else Color(0xFFE53935)

                val infiniteTransition = rememberInfiniteTransition(label = "")
                val blinkColor by infiniteTransition.animateColor(
                    initialValue = if (status == "OK") Color(0xFF43A047) else Color(0xFFE53935),
                    targetValue = if (status == "OK") Color(0xFF8BD58E) else Color(0xFFFA7E75),
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 600),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "blinkColor"
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = blinkColor)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = status,
                            color = Color.White,
                            fontSize = 60.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(16.dp))

                if (viewModel.confidences.value.isNotEmpty()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Tingkat Kepercayaan Model:", fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(8.dp))
                            viewModel.confidences.value.forEach { (label, prob) ->
                                Text(
                                    text = "$label: ${(prob * 100).toInt()}%",
                                    fontSize = 16.sp
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (viewModel.showUploadButton.value) {
                    Button(
                        onClick = { viewModel.uploadResult() },
                        enabled = !viewModel.isUploading.value,
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text(if (viewModel.isUploading.value) "Mengunggah..." else "Upload Hasil")
                    }
                }
            }

            LaunchedEffect(viewModel.saveSuccess.value) {
                if (viewModel.saveSuccess.value == true) {
                    Toast.makeText(context, "Data berhasil disimpan!", Toast.LENGTH_SHORT).show()
                    navController.navigate("record_list_shaft_gc") {
                        popUpTo("shaft_gc") { inclusive = true }
                    }
                }
            }
        }
    }
}
