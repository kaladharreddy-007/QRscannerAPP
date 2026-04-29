package com.qrscanner.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.qrscanner.app.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var excelManager: ExcelManager
    private lateinit var cameraExecutor: ExecutorService

    private var isProcessing = false   // Prevents double-processing same frame

    companion object {
        private val TAG = MainActivity::class.java.simpleName
        private val REQUIRED_PERMISSIONS = mutableListOf(
            Manifest.permission.CAMERA
        ).apply {
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }.toTypedArray()
    }

    // ─── Permission Launcher ─────────────────────────────────────────────────

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            startCamera()
        } else {
            showToast("Permissions denied – camera and storage are required")
            binding.tvPermissionMsg.visibility = View.VISIBLE
            binding.tvPermissionMsg.text =
                "Camera permission is required.\nPlease enable it in Settings."
        }
    }

    // ─── Lifecycle ───────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        excelManager = ExcelManager(applicationContext)
        cameraExecutor = Executors.newSingleThreadExecutor()

        setupUI()
        checkAndRequestPermissions()
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }

    // ─── UI Setup ────────────────────────────────────────────────────────────

    private fun setupUI() {
        // Open Excel button
        binding.btnOpenExcel.setOnClickListener { openExcelFile() }

        // Scan count refresh
        updateScanCount()
    }

    private fun updateScanCount() {
        lifecycleScope.launch(Dispatchers.IO) {
            val count = excelManager.getScanCount()
            withContext(Dispatchers.Main) {
                binding.tvScanCount.text = "Total scans saved: $count"
            }
        }
    }

    // ─── Permissions ─────────────────────────────────────────────────────────

    private fun checkAndRequestPermissions() {
        if (allPermissionsGranted()) {
            startCamera()
        } else {
            permissionLauncher.launch(REQUIRED_PERMISSIONS)
        }
    }

    private fun allPermissionsGranted() = REQUIRED_PERMISSIONS.all {
        ContextCompat.checkSelfPermission(baseContext, it) == PackageManager.PERMISSION_GRANTED
    }

    // ─── Camera Setup ────────────────────────────────────────────────────────

    @androidx.camera.core.ExperimentalGetImage
    private fun startCamera() {
        binding.tvPermissionMsg.visibility = View.GONE

        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            // Preview use case
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.cameraPreview.surfaceProvider)
            }

            // Image analysis use case
            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { analysis ->
                    analysis.setAnalyzer(
                        cameraExecutor,
                        QRScannerAnalyzer { qrValue ->
                            onQrScanned(qrValue)
                        }
                    )
                }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis
                )
                Log.d(TAG, "Camera bound successfully")
            } catch (e: Exception) {
                Log.e(TAG, "Camera binding failed", e)
                showToast("Failed to start camera: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    // ─── QR Scan Handler ─────────────────────────────────────────────────────

    /**
     * Called on the camera executor thread when a QR code is detected.
     * Jumps to IO for Excel work, then updates UI on main thread.
     */
    private fun onQrScanned(qrValue: String) {
        if (isProcessing) return
        isProcessing = true

        lifecycleScope.launch(Dispatchers.IO) {
            val result = excelManager.saveScan(qrValue)

            withContext(Dispatchers.Main) {
                when (result) {
                    is SaveResult.Saved -> {
                        showScanResult(
                            message = "✅  Saved to Excel",
                            isSuccess = true,
                            qrValue = qrValue
                        )
                        updateScanCount()
                    }
                    is SaveResult.Duplicate -> {
                        showScanResult(
                            message = "⚠️  Duplicate QR – already saved",
                            isSuccess = false,
                            qrValue = qrValue
                        )
                    }
                    is SaveResult.Empty -> {
                        // Silently ignore empty QR content
                    }
                    is SaveResult.Error -> {
                        showScanResult(
                            message = "❌  Error: ${result.message}",
                            isSuccess = false,
                            qrValue = qrValue
                        )
                    }
                }
                // Reset after short delay so user can see the banner
                binding.root.postDelayed({
                    isProcessing = false
                    hideScanResult()
                }, 2000)
            }
        }
    }

    // ─── Status Banner ───────────────────────────────────────────────────────

    private fun showScanResult(message: String, isSuccess: Boolean, qrValue: String) {
        binding.cardStatus.visibility = View.VISIBLE
        binding.tvStatus.text = message
        binding.tvLastScanned.text = "Last: $qrValue"

        val bgColor = if (isSuccess)
            ContextCompat.getColor(this, R.color.success_green)
        else
            ContextCompat.getColor(this, R.color.warning_amber)

        binding.cardStatus.setCardBackgroundColor(bgColor)
    }

    private fun hideScanResult() {
        binding.cardStatus.visibility = View.GONE
    }

    // ─── Open Excel File ─────────────────────────────────────────────────────

    private fun openExcelFile() {
        val file = excelManager.getExcelFile()
        if (!file.exists()) {
            showToast("No Excel file found yet. Scan a QR code first!")
            return
        }

        try {
            val uri: Uri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                file
            )

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    uri,
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            // Try to open; fallback to sharing if no xlsx viewer installed
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
            } else {
                shareExcelFile(uri)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error opening file", e)
            showToast("Cannot open file: ${e.message}")
        }
    }

    private fun shareExcelFile(uri: Uri) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, "Share QR_Scans.xlsx via"))
    }

    // ─── Helpers ─────────────────────────────────────────────────────────────

    private fun showToast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
