package com.example.isekiparcom.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class ShaftGcViewModelV2(private val context: Context) : ViewModel() {
    private val apiUrl = "http://192.168.173.201/iseki_parcom/public/api"
    private val client = OkHttpClient()

    val currentQr = mutableStateOf<String?>(null)
    val expectedText = mutableStateOf<String?>(null)
    val validationMessage = mutableStateOf<String?>(null)
    val showCaptureButton = mutableStateOf(false)
    val capturedPhotoFile = mutableStateOf<File?>(null)
    val resultStatus = mutableStateOf<String?>(null)
    val predictionText = mutableStateOf<String?>(null)
    val showUploadButton = mutableStateOf(false)
    val saveSuccess = mutableStateOf<Boolean?>(null)

    val showResultPopup = mutableStateOf(false)
    val popupFinished = mutableStateOf(false)
    val isUploading = mutableStateOf(false)

    fun handleQrScanned(rawQr: String) {
        currentQr.value = rawQr
        resetScanStates()
        
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val json = JSONObject().apply {
                    put("qr_code", rawQr)
                }
                val body = RequestBody.create("application/json; charset=utf-8".toMediaType(), json.toString())
                
                val request = Request.Builder()
                    .url("$apiUrl/shaft-gc/plan")
                    .header("Accept", "application/json")
                    .post(body)
                    .build()

                val response = client.newCall(request).execute()
                val responseBodyStr = response.body?.string() ?: "{}"
                val respJson = JSONObject(responseBodyStr)
                
                val status = respJson.optString("status")
                val message = respJson.optString("message")

                withContext(Dispatchers.Main) {
                    validationMessage.value = message
                    if (status == "success" && respJson.optBoolean("required")) {
                        expectedText.value = respJson.optString("expected_text")
                        showCaptureButton.value = true
                    } else {
                        showCaptureButton.value = false
                    }
                }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) {
                    validationMessage.value = "Error: ${e.message}"
                    showCaptureButton.value = false
                }
            }
        }
    }

    fun processImage(bitmap: Bitmap) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // Gunakan OpenCV
                val mat = org.opencv.core.Mat()
                org.opencv.android.Utils.bitmapToMat(bitmap, mat)
                
                // Resize ke ukuran yang konsisten (lebar 500)
                val resizedMat = org.opencv.core.Mat()
                val scale = 500.0 / mat.cols()
                val newHeight = (mat.rows() * scale).toInt()
                org.opencv.imgproc.Imgproc.resize(mat, resizedMat, org.opencv.core.Size(500.0, newHeight.toDouble()))
                
                // Crop area tengah bawah (tempat shaft biasanya berada)
                val startY = (newHeight * 0.4).toInt()
                val endY = (newHeight * 0.9).toInt()
                val startX = (500 * 0.2).toInt()
                val endX = (500 * 0.8).toInt()
                val rect = org.opencv.core.Rect(startX, startY, endX - startX, endY - startY)
                val croppedMat = org.opencv.core.Mat(resizedMat, rect)
                
                // 1. Grayscale
                val gray = org.opencv.core.Mat()
                org.opencv.imgproc.Imgproc.cvtColor(croppedMat, gray, org.opencv.imgproc.Imgproc.COLOR_BGR2GRAY)
                
                // 2. CLAHE (Kontras)
                val clahe = org.opencv.imgproc.Imgproc.createCLAHE(7.0, org.opencv.core.Size(4.0, 4.0))
                val contrast = org.opencv.core.Mat()
                clahe.apply(gray, contrast)
                
                // 3. Gaussian Blur (Hapus noise)
                val blurred = org.opencv.core.Mat()
                org.opencv.imgproc.Imgproc.GaussianBlur(contrast, blurred, org.opencv.core.Size(5.0, 5.0), 0.0)
                
                // 4. Canny Edge
                val edges = org.opencv.core.Mat()
                org.opencv.imgproc.Imgproc.Canny(blurred, edges, 50.0, 150.0)
                
                // 5. Dilation (Tebalkan garis tepi)
                val kernel = org.opencv.core.Mat.ones(3, 3, org.opencv.core.CvType.CV_8U)
                val thickEdges = org.opencv.core.Mat()
                org.opencv.imgproc.Imgproc.dilate(edges, thickEdges, kernel)
                
                // Hitung jumlah piksel putih (garis terdeteksi)
                val whitePixelsCount = org.opencv.core.Core.countNonZero(thickEdges)
                
                // Ambang batas jumlah piksel putih. 
                // Jika banyak garis (lekukan panjang), maka piksel putih akan di atas ambang batas.
                val thresholdScore = 100
                
                Log.d("ShaftGcViewModelV2", "OpenCV White Pixels (Edges): $whitePixelsCount, Target Threshold: $thresholdScore")
                
                val predictedCode = if (whitePixelsCount > thresholdScore) "gc_25" else "gc_23"
                
                val expected = expectedText.value ?: ""
                val result = if (predictedCode.trim() == expected.trim()) "OK" else "NG"

                val compressedFile = compressBitmap(bitmap, 500)

                withContext(Dispatchers.Main) {
                    resultStatus.value = result
                    predictionText.value = predictedCode
                    capturedPhotoFile.value = compressedFile
                    showUploadButton.value = true

                    showResultPopup.value = true
                    popupFinished.value = false

                    viewModelScope.launch {
                        delay(2000)
                        showResultPopup.value = false
                        popupFinished.value = true
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    resultStatus.value = "ERROR"
                    showUploadButton.value = false
                }
            }
        }
    }

    private fun compressBitmap(bitmap: Bitmap, maxSizeKB: Int = 500): File {
        val file = File(context.cacheDir, "shaft_gc_v2_${System.currentTimeMillis()}.jpg")
        var quality = 90
        do {
            val stream = FileOutputStream(file)
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            stream.flush()
            stream.close()
            quality -= 10
        } while (file.length() > maxSizeKB * 1024 && quality > 10)
        return file
    }

    fun uploadResult() {
        if (isUploading.value) return
        isUploading.value = true

        val qr = currentQr.value ?: run { isUploading.value = false; return }
        val expected = expectedText.value ?: run { isUploading.value = false; return }
        val result = resultStatus.value ?: run { isUploading.value = false; return }
        val photoFile = capturedPhotoFile.value ?: run { isUploading.value = false; return }
        val predicted = predictionText.value ?: result

        val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("qr_code", qr)
            .addFormDataPart("result_status", result)
            .addFormDataPart("expected_text", expected)
            .addFormDataPart("prediction_text", predicted)

        val fileBody = RequestBody.create("image/jpeg".toMediaType(), photoFile)
        multipart.addFormDataPart("photo", photoFile.name, fileBody)

        val requestBody = multipart.build()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val request = Request.Builder()
                    .url("$apiUrl/shaft-gc/save")
                    .header("Accept", "application/json")
                    .post(requestBody)
                    .build()
                val response = client.newCall(request).execute()
                val responseBodyStr = response.body?.string() ?: "{}"
                val json = JSONObject(responseBodyStr)
                if (json.optString("status") == "success") {
                    withContext(Dispatchers.Main) {
                        saveSuccess.value = true
                        isUploading.value = false
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Upload gagal", Toast.LENGTH_LONG).show()
                        isUploading.value = false
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Gagal mengunggah: ${e.message}", Toast.LENGTH_LONG).show()
                    isUploading.value = false
                }
            }
        }
    }

    private fun resetScanStates() {
        expectedText.value = null
        validationMessage.value = null
        showCaptureButton.value = false
        resultStatus.value = null
        capturedPhotoFile.value = null
        showUploadButton.value = false
        saveSuccess.value = null
        isUploading.value = false
    }
}

class ShaftGcViewModelV2Factory(private val context: Context) : androidx.lifecycle.ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ShaftGcViewModelV2::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ShaftGcViewModelV2(context) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
