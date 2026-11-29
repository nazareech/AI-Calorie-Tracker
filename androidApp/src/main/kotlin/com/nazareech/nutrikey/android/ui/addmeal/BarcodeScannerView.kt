package com.nazareech.nutrikey.android.ui.addmeal

import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

enum class ScannerMode {
    RETAIL_BARCODES,
    QR_CODE,
}

/**
 * Live CameraX + ML Kit code scanner supporting retail food barcodes
 * (EAN-13, EAN-8, UPC-A, UPC-E, CODE-128) and friend invite QR codes.
 * Automatically stops emitting after the first valid detection and releases camera
 * and analyzer resources on disposal.
 */
@Composable
fun BarcodeScannerView(
    onBarcodeDetected: (String) -> Unit,
    modifier: Modifier = Modifier,
    mode: ScannerMode = ScannerMode.RETAIL_BARCODES,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnBarcodeDetected by rememberUpdatedState(onBarcodeDetected)

    val detected = remember(mode) { AtomicBoolean(false) }
    val disposed = remember(mode) { AtomicBoolean(false) }
    val cameraProviderRef = remember(mode) { AtomicReference<ProcessCameraProvider?>(null) }
    val analysisExecutor = remember(mode) { Executors.newSingleThreadExecutor() }
    val scanner = remember(mode) {
        val optionsBuilder = BarcodeScannerOptions.Builder()
        when (mode) {
            ScannerMode.RETAIL_BARCODES -> optionsBuilder.setBarcodeFormats(
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128,
            )

            ScannerMode.QR_CODE -> optionsBuilder.setBarcodeFormats(
                Barcode.FORMAT_QR_CODE,
            )
        }
        BarcodeScanning.getClient(optionsBuilder.build())
    }

    DisposableEffect(lifecycleOwner, mode) {
        onDispose {
            disposed.set(true)
            runCatching { cameraProviderRef.getAndSet(null)?.unbindAll() }
            runCatching { scanner.close() }
            analysisExecutor.shutdown()
        }
    }

    val frameAccent = MaterialTheme.colorScheme.primary

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                val previewView = PreviewView(viewContext).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }

                val mainExecutor = ContextCompat.getMainExecutor(viewContext)
                val cameraProviderFuture = ProcessCameraProvider.getInstance(viewContext)
                cameraProviderFuture.addListener(
                    {
                        if (disposed.get()) return@addListener
                        val provider = runCatching { cameraProviderFuture.get() }.getOrNull()
                            ?: return@addListener
                        cameraProviderRef.set(provider)

                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { imageAnalysis ->
                                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                    processBarcodeImageProxy(
                                        imageProxy = imageProxy,
                                        scanner = scanner,
                                        detectedFlag = detected,
                                        disposedFlag = disposed,
                                        onDetected = { rawValue ->
                                            mainExecutor.execute {
                                                if (!disposed.get()) {
                                                    latestOnBarcodeDetected(rawValue)
                                                }
                                            }
                                        },
                                    )
                                }
                            }

                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                        }
                    },
                    mainExecutor,
                )

                previewView
            },
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 4.dp.toPx()
            val cornerLen = 28.dp.toPx()
            val boxWidth: Float
            val boxHeight: Float
            if (mode == ScannerMode.QR_CODE) {
                val side = minOf(size.width, size.height) * 0.68f
                boxWidth = side
                boxHeight = side
            } else {
                boxWidth = size.width * 0.74f
                boxHeight = size.height * 0.50f
            }
            val left = (size.width - boxWidth) / 2f
            val top = (size.height - boxHeight) / 2f
            val right = left + boxWidth
            val bottom = top + boxHeight

            // Top-left corner
            drawLine(frameAccent, Offset(left, top), Offset(left + cornerLen, top), strokePx, StrokeCap.Round)
            drawLine(frameAccent, Offset(left, top), Offset(left, top + cornerLen), strokePx, StrokeCap.Round)
            // Top-right corner
            drawLine(frameAccent, Offset(right, top), Offset(right - cornerLen, top), strokePx, StrokeCap.Round)
            drawLine(frameAccent, Offset(right, top), Offset(right, top + cornerLen), strokePx, StrokeCap.Round)
            // Bottom-left corner
            drawLine(frameAccent, Offset(left, bottom), Offset(left + cornerLen, bottom), strokePx, StrokeCap.Round)
            drawLine(frameAccent, Offset(left, bottom), Offset(left, bottom - cornerLen), strokePx, StrokeCap.Round)
            // Bottom-right corner
            drawLine(frameAccent, Offset(right, bottom), Offset(right - cornerLen, bottom), strokePx, StrokeCap.Round)
            drawLine(frameAccent, Offset(right, bottom), Offset(right, bottom - cornerLen), strokePx, StrokeCap.Round)
        }
    }
}

@OptIn(ExperimentalGetImage::class)
private fun processBarcodeImageProxy(
    imageProxy: ImageProxy,
    scanner: BarcodeScanner,
    detectedFlag: AtomicBoolean,
    disposedFlag: AtomicBoolean,
    onDetected: (String) -> Unit,
) {
    if (detectedFlag.get() || disposedFlag.get()) {
        imageProxy.close()
        return
    }
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }

    val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
    scanner.process(inputImage)
        .addOnSuccessListener { barcodes ->
            val value = barcodes.firstNotNullOfOrNull { barcode ->
                barcode.rawValue?.trim()?.takeIf { it.isNotEmpty() }
            }
            if (value != null && detectedFlag.compareAndSet(false, true)) {
                onDetected(value)
            }
        }
        .addOnCompleteListener {
            imageProxy.close()
        }
}
