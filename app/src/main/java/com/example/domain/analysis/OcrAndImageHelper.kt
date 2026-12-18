package com.example.domain.analysis

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

data class ImageExtractionResult(
    val extractedText: String,
    val qrPayloads: List<String>,
    val previewBitmap: Bitmap?,
    val errorMessage: String? = null,
    val exposedSecretTypes: List<String> = emptyList(),
    val extractionDurationMs: Long = 0L
) {
    val containsExposedSecret: Boolean get() = exposedSecretTypes.isNotEmpty()
}

object OcrAndImageHelper {

    private const val MAX_IMAGE_BYTES = 18L * 1024L * 1024L
    private const val MAX_DECODE_DIMENSION = 12_000
    private const val MAX_DECODE_PIXELS = 50_000_000L
    private const val TARGET_OCR_DIM = 1280

    /**
     * Masks exposed API keys, private keys, OTPs, tokens, and PII locally before storing
     * or forwarding OCR text to external AI services.
     */
    fun maskAndInspectOcrText(rawOcrText: String): Pair<String, List<String>> {
        if (rawOcrText.isBlank()) return "" to emptyList()
        val res = SensitiveDataRedactor.redactForPolicy(
            input = rawOcrText,
            policy = SanitizationPolicy.LOCAL_PERSISTENCE,
            maskContactIdentifiers = true
        )
        return res.sanitizedText to res.detectedTypes
    }

    suspend fun extractFromImageUri(context: Context, uri: Uri): ImageExtractionResult =
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
                return@withContext ImageExtractionResult(
                    extractedText = "",
                    qrPayloads = emptyList(),
                    previewBitmap = null,
                    errorMessage = "Unsupported image source. Please pick an image using the Android Photo Picker.",
                    extractionDurationMs = System.currentTimeMillis() - started
                )
            }

            try {
                val cr = context.contentResolver
                val sizeOk = cr.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    afd.length <= 0 || afd.length <= MAX_IMAGE_BYTES
                } ?: true
                if (!sizeOk) {
                    return@withContext ImageExtractionResult(
                        extractedText = "",
                        qrPayloads = emptyList(),
                        previewBitmap = null,
                        errorMessage = "Selected image is larger than 18 MB. Please choose a smaller screenshot.",
                        extractionDurationMs = System.currentTimeMillis() - started
                    )
                }

                val bitmap = decodeDownsampledBitmap(context, uri, maxDim = TARGET_OCR_DIM)
                    ?: return@withContext ImageExtractionResult(
                        extractedText = "",
                        qrPayloads = emptyList(),
                        previewBitmap = null,
                        errorMessage = "Could not decode the selected image file safely.",
                        extractionDurationMs = System.currentTimeMillis() - started
                    )

                val inputImage = InputImage.fromBitmap(bitmap, 0)
                val (ocrText, qrValues) = coroutineScope {
                    val ocrDeferred = async { runTextRecognition(inputImage) }
                    val qrDeferred = async { runBarcodeScan(inputImage) }
                    ocrDeferred.await() to qrDeferred.await()
                }
                val (maskedText, secretLabels) = maskAndInspectOcrText(ocrText.trim())

                ImageExtractionResult(
                    extractedText = maskedText,
                    qrPayloads = qrValues,
                    previewBitmap = bitmap,
                    exposedSecretTypes = secretLabels,
                    extractionDurationMs = (System.currentTimeMillis() - started).coerceAtLeast(0L)
                )
            } catch (_: Exception) {
                ImageExtractionResult(
                    extractedText = "",
                    qrPayloads = emptyList(),
                    previewBitmap = null,
                    errorMessage = "Failed to inspect the selected image safely.",
                    extractionDurationMs = (System.currentTimeMillis() - started).coerceAtLeast(0L)
                )
            }
        }

    private fun decodeDownsampledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsOpened = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
            true
        } ?: false
        if (!boundsOpened) return null

        val w = opts.outWidth
        val h = opts.outHeight
        if (w <= 0 || h <= 0) return null
        if (w > MAX_DECODE_DIMENSION || h > MAX_DECODE_DIMENSION || w.toLong() * h.toLong() > MAX_DECODE_PIXELS) {
            return null
        }

        var sample = 1
        while (w / sample > maxDim || h / sample > maxDim) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }

    private suspend fun runTextRecognition(image: InputImage): String =
        suspendCancellableCoroutine { cont ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    recognizer.close()
                    if (cont.isActive) cont.resume(visionText.text.orEmpty())
                }
                .addOnFailureListener {
                    recognizer.close()
                    if (cont.isActive) cont.resume("")
                }
        }

    private suspend fun runBarcodeScan(image: InputImage): List<String> =
        suspendCancellableCoroutine { cont ->
            val scanner = BarcodeScanning.getClient()
            scanner.process(image)
                .addOnSuccessListener { barcodes ->
                    scanner.close()
                    val values = barcodes.mapNotNull { it.rawValue?.takeIf { s -> s.isNotBlank() } }.distinct()
                    if (cont.isActive) cont.resume(values)
                }
                .addOnFailureListener {
                    scanner.close()
                    if (cont.isActive) cont.resume(emptyList())
                }
        }
}
