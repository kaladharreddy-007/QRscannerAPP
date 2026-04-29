package com.qrscanner.app

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage

/**
 * CameraX ImageAnalysis.Analyzer that feeds frames to ML Kit barcode scanner.
 *
 * - Detects all barcode formats (prioritises QR_CODE)
 * - Fires [onQrDetected] at most once per [COOLDOWN_MS] to prevent rapid-fire duplicates
 * - Caller is responsible for posting results to the UI thread
 */
class QRScannerAnalyzer(
    private val onQrDetected: (String) -> Unit
) : ImageAnalysis.Analyzer {

    companion object {
        /** Minimum milliseconds between successive scan events. */
        private const val COOLDOWN_MS = 2000L
    }

    private val options = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_QR_CODE,
            Barcode.FORMAT_AZTEC,
            Barcode.FORMAT_DATA_MATRIX
        )
        .build()

    private val scanner = BarcodeScanning.getClient(options)

    @Volatile
    private var lastScanTime = 0L

    @androidx.camera.core.ExperimentalGetImage
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromMediaImage(
            mediaImage,
            imageProxy.imageInfo.rotationDegrees
        )

        scanner.process(inputImage)
            .addOnSuccessListener { barcodes ->
                val now = System.currentTimeMillis()
                if (barcodes.isNotEmpty() && now - lastScanTime >= COOLDOWN_MS) {
                    val rawValue = barcodes.firstOrNull { it.rawValue != null }?.rawValue
                    if (rawValue != null) {
                        lastScanTime = now
                        onQrDetected(rawValue)
                    }
                }
            }
            .addOnFailureListener {
                // Silently ignore per-frame failures
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }
}
