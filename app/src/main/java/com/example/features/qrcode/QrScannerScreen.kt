package com.example.features.qrcode

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.core.common.ShareHelper
import com.example.core.design.LrErrorState
import com.example.core.design.LrFileSelectorRow
import com.example.core.design.LrPermissionCard
import com.example.core.design.LrPrimaryButton
import com.example.core.design.LrSecondaryButton
import com.example.core.design.LrTopBar
import com.example.core.security.SanitizationPolicy
import com.example.core.security.SensitiveDataRedactor
import com.example.domain.analysis.ImageExtractionResult
import com.example.domain.analysis.QrAnalyzer
import com.example.domain.model.AnalysisResult
import com.example.ui.theme.LocalLrColors
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

@OptIn(ExperimentalGetImage::class)
@Composable
fun QrScannerScreen(
    ocrResult: ImageExtractionResult?,
    onSelectImageForQr: (Uri) -> Unit,
    onAnalyzeDecodedPayload: (String, (AnalysisResult) -> Unit) -> Unit,
    onNavigateToResult: (AnalysisResult) -> Unit,
    onBack: () -> Unit,
    onClearQrOcr: () -> Unit = {}
) {
    val colors = LocalLrColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDeniedOnce by rememberSaveable { mutableStateOf(false) }
    var decodedPayload by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { onClearQrOcr() }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) permissionDeniedOnce = true
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onSelectImageForQr(uri)
    }

    LaunchedEffect(ocrResult) {
        val found = ocrResult?.qrPayloads?.firstOrNull()
        if (!found.isNullOrBlank()) {
            decodedPayload = found
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.primaryBackground),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
        ) {
            LrTopBar(title = "QR code analysis", onBack = onBack)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "LR decodes QR codes safely before any website, Wi-Fi network, or UPI payment app is opened.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText
                )

                if (decodedPayload == null) {
                    if (!hasCameraPermission) {
                        LrPermissionCard(
                            title = "Camera access for live QR scanning",
                            explanation = if (permissionDeniedOnce) {
                                "Camera permission was denied. You can enable it in Android Settings or select a QR screenshot image below without camera permission."
                            } else {
                                "LR requests camera access only when you tap Scan with Camera. Images are processed on-device."
                            },
                            grantLabel = if (permissionDeniedOnce) "Open App Settings" else "Allow camera scan",
                            onGrantClick = {
                                if (permissionDeniedOnce) {
                                    ShareHelper.openAppSettings(context)
                                } else {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                            },
                            secondaryLabel = if (permissionDeniedOnce) "Retry permission" else null,
                            onSecondaryClick = if (permissionDeniedOnce) {
                                { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) }
                            } else null
                        )
                    } else {
                        val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
                        val barcodeScanner = remember { BarcodeScanning.getClient() }
                        DisposableEffect(Unit) {
                            onDispose {
                                cameraExecutor.shutdown()
                                barcodeScanner.close()
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(280.dp)
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    val previewView = PreviewView(ctx)
                                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                    cameraProviderFuture.addListener({
                                        try {
                                            val provider = cameraProviderFuture.get()
                                            val preview = Preview.Builder().build().also {
                                                it.surfaceProvider = previewView.surfaceProvider
                                            }
                                            val analysis = ImageAnalysis.Builder()
                                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                                .build()
                                            analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                                val mediaImage = imageProxy.image
                                                if (mediaImage != null) {
                                                    val inputImage = InputImage.fromMediaImage(
                                                        mediaImage,
                                                        imageProxy.imageInfo.rotationDegrees
                                                    )
                                                    barcodeScanner.process(inputImage)
                                                        .addOnSuccessListener { barcodes ->
                                                            val raw = barcodes.firstOrNull()?.rawValue
                                                            if (!raw.isNullOrBlank()) {
                                                                decodedPayload = raw
                                                            }
                                                        }
                                                        .addOnCompleteListener {
                                                            imageProxy.close()
                                                        }
                                                } else {
                                                    imageProxy.close()
                                                }
                                            }
                                            provider.unbindAll()
                                            provider.bindToLifecycle(
                                                lifecycleOwner,
                                                CameraSelector.DEFAULT_BACK_CAMERA,
                                                preview,
                                                analysis
                                            )
                                        } catch (_: Exception) {
                                        }
                                    }, ContextCompat.getMainExecutor(ctx))
                                    previewView
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    LrFileSelectorRow(
                        title = "Scan QR from image",
                        subtitle = "Choose a screenshot or saved QR photo via Photo Picker",
                        icon = Icons.Outlined.ImageSearch,
                        onClick = {
                            imagePickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        testTag = "qr_pick_image_button"
                    )

                    if (ocrResult != null && ocrResult.errorMessage != null) {
                        LrErrorState(
                            title = "Could not inspect image",
                            message = ocrResult.errorMessage
                        )
                    } else if (ocrResult != null && ocrResult.qrPayloads.isEmpty()) {
                        LrErrorState(
                            title = "No QR code found",
                            message = "The selected image did not contain a readable QR code."
                        )
                    }
                } else {
                    val payload = decodedPayload.orEmpty()
                    val previewPayload = remember(payload) {
                        SensitiveDataRedactor.redactForPolicy(
                            input = payload,
                            policy = SanitizationPolicy.LOCAL_PERSISTENCE
                        ).sanitizedText.take(500)
                    }
                    val previewSummary = remember(payload) {
                        QrAnalyzer.analyzePayload(payload, isOffline = true)
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = colors.secondaryBackground,
                        border = BorderStroke(1.5.dp, colors.primaryText),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Decoded QR content (not opened)",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.primaryText
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = previewPayload,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.primaryText
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Identified type: ${previewSummary.sanitizedTitle}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText
                            )
                        }
                    }

                    LrPrimaryButton(
                        text = "Inspect full safety report",
                        onClick = {
                            onAnalyzeDecodedPayload(payload) { result ->
                                onNavigateToResult(result)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "qr_analyze_payload_button"
                    )

                    LrSecondaryButton(
                        text = "Scan another QR code",
                        onClick = {
                            decodedPayload = null
                            onClearQrOcr()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
