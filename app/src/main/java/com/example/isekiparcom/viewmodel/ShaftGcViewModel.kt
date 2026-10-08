package com.example.isekiparcom.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.isekiparcom.utils.TfliteInference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class ShaftGcViewModel(private val context: Context) : ViewModel() {
    private val apiUrl = "http://192.168.173.201/iseki_parcom/public/api"
    private val client = OkHttpClient()
    
    // Tflite model setup - ensure assets/shaft_gc exists
    private val tflite = try {
        TfliteInference(context, "shaft_gc/model_unquant.tflite", "shaft_gc/labels.txt")
    } catch (e: Exception) {
        Log.e("VM", "Failed to load tflite model", e)
        null
    }

    val currentQr = mutableStateOf<String?>(null)
    val expectedText = mutableStateOf<String?>(null)
    val validationMessage = mutableStateOf<String?>(null)
    val showCaptureButton = mutableStateOf(false)
    val capturedPhotoFile = mutableStateOf<File?>(null)
    val resultStatus = mutableStateOf<String?>(null)
    val confidences = mutableStateOf<Map<String, Float>>(emptyMap())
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
                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = RequestBody.create(mediaType, json.toString())
                
                val requestUrl = "$apiUrl/shaft-gc/plan"
                Log.d("API_DEBUG", "POST Request to: $requestUrl")
                Log.d("API_DEBUG", "Payload: ${json.toString()}")

                val request = Request.Builder()
                    .url(requestUrl)
                    .header("Accept", "application/json")
                    .post(body)
                    .build()

                val response = client.newCall(request).execute()
                val responseBodyStr = response.body?.string() ?: "{}"
                
                Log.d("API_DEBUG", "Response Code: ${response.code}")
                Log.d("API_DEBUG", "Response Body: $responseBodyStr")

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
                val tfliteResult = tflite?.runWithResult(bitmap)
                var predictedCode = tfliteResult?.predictedCode ?: "UNKNOWN"
                
                // --- LOGIKA OVERRIDE THRESHOLD ---
                // Jika kepercayaan model untuk "gc_25" mencapai threshold tertentu (misal 20%), 
                // paksa hasil tebakan menjadi gc_25.
                // Anda bisa mengubah angka 0.2f (20%) ini sesuai keinginan!
                val gc25Confidence = tfliteResult?.confidences?.get("gc_25") ?: 0f
                if (gc25Confidence > 0.5f) { // Jika lebih dari 15% yakin itu gc_25
                    predictedCode = "gc_25"
                }
                
                val expected = expectedText.value ?: ""
                val result = if (predictedCode.trim() == expected.trim()) "OK" else "NG"

                val compressedFile = compressBitmap(bitmap, 500)

                withContext(Dispatchers.Main) {
                    confidences.value = tfliteResult?.confidences ?: emptyMap()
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
        val file = File(context.cacheDir, "shaft_gc_${System.currentTimeMillis()}.jpg")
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

    override fun onCleared() {
        tflite?.close()
        super.onCleared()
    }
}
