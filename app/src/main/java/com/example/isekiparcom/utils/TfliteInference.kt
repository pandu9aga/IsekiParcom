package com.example.isekiparcom.utils

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.support.common.FileUtil
import org.tensorflow.lite.support.common.ops.NormalizeOp
import org.tensorflow.lite.support.image.ImageProcessor
import org.tensorflow.lite.support.image.TensorImage
import org.tensorflow.lite.support.image.ops.ResizeOp
import java.io.FileInputStream
import java.io.IOException
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

class TfliteInference(
    context: Context,
    modelAssetPath: String, // Contoh: "ring_synchronizer/model_unquant.tflite"
    labelsAssetPath: String, // Contoh: "ring_synchronizer/labels.txt"
    private val mean: Float = 0f,
    private val std: Float = 255f
) {
    private var interpreter: Interpreter? = null
    private var labels = listOf<String>()

    companion object {
        private const val TAG = "TfliteInference"
    }

    init {
        try {
            // 1. Muat model dari Assets
            val modelBuffer = loadModelFile(context, modelAssetPath)
            interpreter = Interpreter(modelBuffer)

            // 2. Muat labels dari Assets
            labels = loadLabels(context, labelsAssetPath)

            Log.d(TAG, "Model loaded successfully from: $modelAssetPath")
            Log.d(TAG, "Labels loaded: ${labels.size} classes")
            // Log.d(TAG, "Full Labels list: $labels") // Comment jika terlalu panjang

        } catch (e: Exception) {
            Log.e(TAG, "Error initializing TFLite from paths: $modelAssetPath, $labelsAssetPath", e)
            e.printStackTrace()
        }
    }

    // Fungsi untuk memuat model dari assets
    private fun loadModelFile(context: Context, modelPath: String): MappedByteBuffer {
        val fileDescriptor = context.assets.openFd(modelPath)
        val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
        val fileChannel = inputStream.channel
        val startOffset = fileDescriptor.startOffset
        val declaredLength = fileDescriptor.declaredLength
        return fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength).also {
            inputStream.close()
        }
    }

    private fun loadLabels(context: Context, labelsPath: String): List<String> {
        return context.assets.open(labelsPath)
            .bufferedReader()
            .readLines()
            .filter { it.isNotBlank() } // 🔥 Filter baris kosong
    }

    fun run(bitmap: Bitmap): String {
        val interpreter = this.interpreter ?: run {
            Log.e(TAG, "Interpreter is null")
            return "unknown"
        }

        if (labels.isEmpty()) {
            Log.e(TAG, "Labels list is empty")
            return "unknown"
        }

        try {
            val inputShape = interpreter.getInputTensor(0).shape()
            Log.d(TAG, "Model input shape: ${inputShape.contentToString()}")

            val height = inputShape[1]
            val width = inputShape[2]

            Log.d(TAG, "Resizing image to: $width x $height")

            // 1. Resize manual terlebih dahulu (agar proses piksel tidak terlalu berat)
            val scaledBitmap = Bitmap.createScaledBitmap(bitmap, width, height, true)
            
            // 2. Terapkan Edge Enhancement JIKA modelnya Shaft GC
            // (Kita asumsikan label "shaft_gc" atau modelnya untuk shaft gc. Karena kita tidak simpan path, 
            // kita bisa cek dari labels apakah ini model shaft gc).
            val isShaftGc = labels.any { it.contains("gc_23", ignoreCase = true) || it.contains("gc_25", ignoreCase = true) }
            
            val finalBitmap = if (isShaftGc) {
                Log.d(TAG, "Applying manual Edge Enhancement for Shaft GC...")
                enhanceEdges(scaledBitmap)
            } else {
                scaledBitmap
            }

            val tensorImage = TensorImage.fromBitmap(finalBitmap)
            val processor = ImageProcessor.Builder()
                // ResizeOp kita hilangkan dari sini karena sudah di-resize manual di atas
                .add(NormalizeOp(mean, std))
                .build()
            val resized = processor.process(tensorImage)

            val outputBuffer = org.tensorflow.lite.support.tensorbuffer.TensorBuffer
                .createFixedSize(intArrayOf(1, labels.size), org.tensorflow.lite.DataType.FLOAT32)

            interpreter.run(resized.buffer, outputBuffer.buffer)

            val probabilities = outputBuffer.floatArray
            
            // 🔥 Log all probabilities for debugging
            Log.d(TAG, "=== ALL PROBABILITIES ===")
            probabilities.forEachIndexed { index, prob ->
                val labelAt = labels.getOrNull(index) ?: "???"
                Log.d(TAG, "Index $index ($labelAt): ${"%.6f".format(prob)}")
            }
            Log.d(TAG, "Raw output probabilities size: ${probabilities.size}")

            val maxIndex = probabilities.indices.maxByOrNull { probabilities[it] } ?: 0
            val confidence = probabilities[maxIndex]

            val predictedLabel = labels.getOrNull(maxIndex) ?: "unknown"
            Log.d(TAG, "Raw predicted label: '$predictedLabel', Index: $maxIndex, Confidence: $confidence")

            // 🔧 Ambil bagian angka saja (jika formatnya "0 12345")
            val extractedCode = extractCode(predictedLabel)
            Log.d(TAG, "Extracted code: '$extractedCode'")

            return extractedCode
        } catch (e: Exception) {
            Log.e(TAG, "Error during inference", e)
            e.printStackTrace()
            return "unknown"
        }
    }

    private fun extractCode(label: String): String {
        val parts = label.trim().split("\\s+".toRegex())
        if (parts.size >= 2) {
            // Ambil semua bagian mulai dari indeks 1 (part ke-2) hingga akhir
            return parts.subList(1, parts.size).joinToString(" ")
        }
        return label.trim()
    }

    fun close() {
        try {
            interpreter?.close()
            interpreter = null
            Log.d(TAG, "TFLite interpreter closed")
        } catch (e: Exception) {
            Log.e(TAG, "Error closing interpreter", e)
        }
    }

    // Fungsi Kotlin Manual untuk meniru Canny Edge Detection & Binarization
    private fun enhanceEdges(src: Bitmap): Bitmap {
        val width = src.width
        val height = src.height
        val dest = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        val pixels = IntArray(width * height)
        src.getPixels(pixels, 0, width, 0, 0, width, height)

        // 1. Grayscale (Hitam Putih)
        val grayPixels = IntArray(width * height)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = (p shr 16) and 0xff
            val g = (p shr 8) and 0xff
            val b = p and 0xff
            val gray = (r * 0.299 + g * 0.587 + b * 0.114).toInt()
            grayPixels[i] = gray
        }

        // 2. Laplacian Edge Filter (Deteksi Garis) & Thresholding
        val edgePixels = IntArray(width * height)
        val threshold = 35 // Sensitivitas (semakin kecil, semakin banyak debu terdeteksi jadi tepi)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val idx = y * width + x

                // Abaikan tepi gambar (border)
                if (y == 0 || y == height - 1 || x == 0 || x == width - 1) {
                    edgePixels[idx] = 0xFFFFFFFF.toInt() // Putih
                    continue
                }

                val top = grayPixels[idx - width]
                val bottom = grayPixels[idx + width]
                val left = grayPixels[idx - 1]
                val right = grayPixels[idx + 1]
                val center = grayPixels[idx]

                // Filter Kernel Laplacian sederhana
                var sum = top + bottom + left + right - 4 * center
                if (sum < 0) sum = -sum // Absolute value
                
                // 3. Thresholding Binarization: Jika terdeteksi tepi (sum > threshold),
                // jadikan Hitam pekat (0), jika tidak jadikan Putih murni (255)
                val color = if (sum > threshold) 0 else 255

                // Encode kembali ke ARGB
                edgePixels[idx] = (0xFF shl 24) or (color shl 16) or (color shl 8) or color
            }
        }

        dest.setPixels(edgePixels, 0, width, 0, 0, width, height)
        return dest
    }
}