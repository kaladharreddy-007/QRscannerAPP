package com.qrscanner.app

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.usermodel.IndexedColors
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Manages all Excel file operations:
 * - Create file + header row if not exists
 * - Read existing QR values into memory
 * - Append new rows
 * - Duplicate detection
 */
class ExcelManager(private val context: Context) {

    companion object {
        const val FILE_NAME = "QR_Scans.xlsx"
        const val SHEET_NAME = "QR Data"
        private val TAG = ExcelManager::class.java.simpleName

        // Column indices
        const val COL_QR_DATA = 0
        const val COL_DATE = 1
        const val COL_TIME = 2
    }

    // ─── In-memory cache for fast duplicate detection ───────────────────────
    // Loaded from Excel on first use; new entries added as they're scanned.
    private val scannedSet = HashSet<String>()
    private var cacheLoaded = false

    /** Returns the Excel file, creating parent dirs as needed. */
    fun getExcelFile(): File {
        val dir = getStorageDir()
        return File(dir, FILE_NAME)
    }

    /**
     * Returns the directory where the Excel file is stored.
     * - Android 10+ : Downloads (no permission needed via MediaStore or app public dir)
     * - Android 9-  : Downloads (WRITE_EXTERNAL_STORAGE used)
     * Falls back to app-private files dir if external storage unavailable.
     */
    private fun getStorageDir(): File {
        return try {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS
            )
            if (downloadsDir.exists() || downloadsDir.mkdirs()) {
                downloadsDir
            } else {
                context.filesDir
            }
        } catch (e: Exception) {
            Log.w(TAG, "Falling back to internal storage: ${e.message}")
            context.filesDir
        }
    }

    // ─── Core public API ─────────────────────────────────────────────────────

    /**
     * Attempt to save a QR scan.
     * @return [SaveResult] indicating success or duplicate.
     */
    fun saveScan(qrData: String): SaveResult {
        val cleaned = qrData.trim()
        if (cleaned.isEmpty()) return SaveResult.Empty

        // Fast in-memory check first
        ensureCacheLoaded()
        if (scannedSet.contains(cleaned)) {
            return SaveResult.Duplicate
        }

        // Safe-write to Excel
        return try {
            appendRowToExcel(cleaned)
            scannedSet.add(cleaned)
            SaveResult.Saved
        } catch (e: Exception) {
            Log.e(TAG, "Failed to write to Excel", e)
            SaveResult.Error(e.message ?: "Unknown error")
        }
    }

    /** Total number of scans saved (excluding header). */
    fun getScanCount(): Int {
        val file = getExcelFile()
        if (!file.exists()) return 0
        return try {
            FileInputStream(file).use { fis ->
                XSSFWorkbook(fis).use { wb ->
                    val sheet = wb.getSheet(SHEET_NAME) ?: return 0
                    // -1 for header row
                    maxOf(0, sheet.lastRowNum)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error reading count", e)
            0
        }
    }

    // ─── Cache management ────────────────────────────────────────────────────

    /** Loads all existing QR values from Excel into [scannedSet]. */
    private fun ensureCacheLoaded() {
        if (cacheLoaded) return
        cacheLoaded = true

        val file = getExcelFile()
        if (!file.exists()) return

        try {
            FileInputStream(file).use { fis ->
                XSSFWorkbook(fis).use { wb ->
                    val sheet = wb.getSheet(SHEET_NAME) ?: return
                    // Row 0 = header, data starts at row 1
                    for (rowIdx in 1..sheet.lastRowNum) {
                        val row = sheet.getRow(rowIdx) ?: continue
                        val cell = row.getCell(COL_QR_DATA) ?: continue
                        val value = when (cell.cellType) {
                            CellType.STRING -> cell.stringCellValue.trim()
                            CellType.NUMERIC -> cell.numericCellValue.toString().trim()
                            else -> ""
                        }
                        if (value.isNotEmpty()) {
                            scannedSet.add(value)
                        }
                    }
                    Log.d(TAG, "Cache loaded: ${scannedSet.size} entries")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error loading cache from Excel", e)
        }
    }

    /** Clears cache (e.g., if file is deleted externally). */
    fun clearCache() {
        scannedSet.clear()
        cacheLoaded = false
    }

    // ─── Excel write logic ───────────────────────────────────────────────────

    private fun appendRowToExcel(qrData: String) {
        val file = getExcelFile()

        val workbook: XSSFWorkbook
        val isNew = !file.exists()

        workbook = if (isNew) {
            createNewWorkbook()
        } else {
            FileInputStream(file).use { fis -> XSSFWorkbook(fis) }
        }

        try {
            val sheet = workbook.getSheet(SHEET_NAME)
                ?: workbook.createSheet(SHEET_NAME).also { applyHeaderRow(workbook, it) }

            // Determine next row index
            val nextRowIdx = if (sheet.lastRowNum == 0 && sheet.getRow(0) == null) 0
            else sheet.lastRowNum + 1

            // Make sure header exists at row 0
            if (isNew || sheet.getRow(0) == null) {
                applyHeaderRow(workbook, sheet)
            }

            // Timestamps
            val now = Date()
            val dateStr = SimpleDateFormat("dd-MM-yyyy", Locale.getDefault()).format(now)
            val timeStr = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now)

            // Append data row
            val row = sheet.createRow(nextRowIdx)
            row.createCell(COL_QR_DATA).setCellValue(qrData)
            row.createCell(COL_DATE).setCellValue(dateStr)
            row.createCell(COL_TIME).setCellValue(timeStr)

            // Auto-size columns for readability
            sheet.setColumnWidth(COL_QR_DATA, 10000)
            sheet.setColumnWidth(COL_DATE, 4000)
            sheet.setColumnWidth(COL_TIME, 4000)

            // Write to disk
            FileOutputStream(file).use { fos -> workbook.write(fos) }
            Log.d(TAG, "Saved: $qrData → row $nextRowIdx")
        } finally {
            workbook.close()
        }
    }

    private fun createNewWorkbook(): XSSFWorkbook {
        val wb = XSSFWorkbook()
        val sheet = wb.createSheet(SHEET_NAME)
        applyHeaderRow(wb, sheet)
        return wb
    }

    private fun applyHeaderRow(wb: XSSFWorkbook, sheet: org.apache.poi.ss.usermodel.Sheet) {
        val headerStyle = wb.createCellStyle().apply {
            fillForegroundColor = IndexedColors.DARK_BLUE.index
            fillPattern = FillPatternType.SOLID_FOREGROUND
            alignment = HorizontalAlignment.CENTER
        }
        val headerFont = wb.createFont().apply {
            bold = true
            color = IndexedColors.WHITE.index
            fontHeightInPoints = 11
        }
        headerStyle.setFont(headerFont)

        val headerRow = sheet.createRow(0)
        listOf("QR Data", "Date", "Time").forEachIndexed { idx, title ->
            headerRow.createCell(idx).apply {
                setCellValue(title)
                cellStyle = headerStyle
            }
        }

        sheet.setColumnWidth(COL_QR_DATA, 10000)
        sheet.setColumnWidth(COL_DATE, 4000)
        sheet.setColumnWidth(COL_TIME, 4000)
    }
}

/** Result of a save attempt. */
sealed class SaveResult {
    object Saved : SaveResult()
    object Duplicate : SaveResult()
    object Empty : SaveResult()
    data class Error(val message: String) : SaveResult()
}
