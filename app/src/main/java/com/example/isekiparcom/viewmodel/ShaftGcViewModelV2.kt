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
                // 1. Resize gambar ke ukuran kecil (300x300)
                // Ini sangat PENTING karena kamera HP memiliki resolusi berbeda (bisa 4K).
                // Jika tidak di-resize, ketebalan piksel garis akan berbeda-beda (bisa 50 piksel, bisa 5 piksel)
                // sehingga jarak perbandingan atas-bawah (y-4 dan y+4) menjadi salah.
                val scaledBitmap = Bitmap.createScaledBitmap(bitmap, 300, 300, true)
                val width = scaledBitmap.width
                val height = scaledBitmap.height
                val pixels = IntArray(width * height)
                scaledBitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                
                // Fokus pada kotak di TENGAH-BAWAH
                val startY = (height * 0.5).toInt()
                val endY = (height * 0.9).toInt()
                val startX = (width * 0.25).toInt()
                val endX = (width * 0.75).toInt()
                
                var maxRowEdgeSum = 0
                
                for (y in startY until endY) {
                    var rowEdgeSum = 0
                    for (x in startX until endX) {
                        val pTop = pixels[(y - 3) * width + x]
                        val pBottom = pixels[(y + 3) * width + x]
                        
                        val grayTop = ((pTop shr 16 and 0xFF) * 0.299 + (pTop shr 8 and 0xFF) * 0.587 + (pTop and 0xFF) * 0.114).toInt()
                        val grayBottom = ((pBottom shr 16 and 0xFF) * 0.299 + (pBottom shr 8 and 0xFF) * 0.587 + (pBottom and 0xFF) * 0.114).toInt()
                        
                        val diff = Math.abs(grayBottom - grayTop)
                        
                        // KUNCI: Abaikan beda warna yang kecil (bayangan, pantulan cahaya, atau tekstur besi halus)
                        // Hanya hitung lonjakan kontras yang sangat tajam (ciri khas garis lekukan dalam)
                        if (diff > 35) {
                            rowEdgeSum += diff
                        }
                    }
                    
                    if (rowEdgeSum > maxRowEdgeSum) {
                        maxRowEdgeSum = rowEdgeSum
                    }
                }
                
                val spanWidth = endX - startX
                // Ambang batas (threshold): Cukup rendah, karena sekarang kita hanya menghitung piksel yang benar-benar kontras tajam.
                // Jika dari 150 piksel (spanWidth), ada sekitar 30 piksel yang membentuk garis gelap tajam (masing-masing skor 40)
                // maka 30 * 40 = 1200. Mari kita set threshold di 1000.
                val thresholdScore = 1000
                
                Log.d("ShaftGcViewModelV2", "Max Row Edge Sum: $maxRowEdgeSum, Target Threshold: $thresholdScore")
                
                val predictedCode = if (maxRowEdgeSum > thresholdScore) "gc_25" else "gc_23"
                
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
