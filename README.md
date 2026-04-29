# QR Scanner → Excel (Android)

A fully offline Android app that scans QR codes and stores results in an Excel file on-device, with duplicate prevention.

---

## ✨ Features

| Feature | Detail |
|---|---|
| QR Scanning | ML Kit — real-time, no button needed |
| Excel Output | Apache POI → `QR_Scans.xlsx` in Downloads |
| Duplicate Block | HashSet (fast) + Excel re-check (safe) |
| Offline | Zero internet required |
| Share / Open | FileProvider intent for any spreadsheet app |

---

## 📁 Project Structure

```
QRScannerApp/
├── app/
│   ├── build.gradle                    ← Dependencies (POI, ML Kit, CameraX)
│   ├── proguard-rules.pro              ← Keeps POI/ML Kit classes
│   └── src/main/
│       ├── AndroidManifest.xml         ← CAMERA + STORAGE permissions
│       ├── java/com/qrscanner/app/
│       │   ├── QRScannerApplication.kt ← MultiDex init
│       │   ├── MainActivity.kt         ← Camera + UI + flow controller
│       │   ├── QRScannerAnalyzer.kt    ← ML Kit image analysis
│       │   └── ExcelManager.kt         ← Apache POI read/write + HashSet cache
│       └── res/
│           ├── layout/activity_main.xml
│           ├── drawable/ic_scan_frame.xml
│           ├── values/{colors,strings,themes}.xml
│           └── xml/file_paths.xml      ← FileProvider paths
├── build.gradle
├── settings.gradle
└── gradle.properties
```

---

## 🔧 Build Requirements

- **Android Studio** Hedgehog (2023.1) or newer
- **Gradle** 8.x
- **compileSdk** 34 / **minSdk** 24 (Android 7+)
- **Java** 8 compatibility (set in build.gradle)

---

## 🚀 How to Build & Run

### 1. Open in Android Studio
```
File → Open → select the QRScannerApp folder
```

### 2. Sync Gradle
Android Studio will auto-sync. If it doesn't:
```
File → Sync Project with Gradle Files
```

### 3. Connect Device / Start Emulator
- Physical device recommended (real camera for QR scanning)
- Enable USB Debugging on device

### 4. Run
```
Run → Run 'app'   (or Shift+F10)
```

---

## 📦 Dependencies Summary

```gradle
// ML Kit – QR / barcode scanning
com.google.mlkit:barcode-scanning:17.2.0

// CameraX – camera preview + frame analysis
androidx.camera:camera-core:1.3.1
androidx.camera:camera-camera2:1.3.1
androidx.camera:camera-lifecycle:1.3.1
androidx.camera:camera-view:1.3.1

// Apache POI – Excel .xlsx read/write
org.apache.poi:poi:5.2.3
org.apache.poi:poi-ooxml:5.2.3
org.apache.xmlbeans:xmlbeans:5.1.1

// MultiDex (Apache POI needs it)
androidx.multidex:multidex:2.0.1

// Coroutines (non-blocking Excel I/O)
org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3
```

---

## 📊 Excel File

**Location:** `Downloads/QR_Scans.xlsx`

**Structure:**

| QR Data       | Date       | Time     |
|---------------|------------|----------|
| ABC123        | 29-04-2026 | 10:45 AM |
| PRODUCT-XYZ   | 29-04-2026 | 10:47 AM |

- Header row is styled: dark blue background, white bold text
- Columns auto-sized on every write
- File created automatically on first scan

---

## 🧠 Duplicate Prevention Logic

```
Scan QR Code
    │
    ▼
Clean input (trim + strip hidden chars)
    │
    ▼
Check HashSet (in-memory, O(1) lookup)
    │
   ┌┴──────────────┐
   │ DUPLICATE?    │ NEW?
   ▼               ▼
Show ⚠️ banner   Open Excel file
(do NOT write)      │
                 Read all rows → populate HashSet (if not loaded)
                    │
                 Append new row
                    │
                 Add to HashSet
                    │
                 Show ✅ banner
```

**Key detail:** The HashSet is populated lazily on the first scan of a session by reading the Excel file. After that, all duplicate checks are O(1) in-memory. The Excel file is the durable source of truth if the app is restarted.

---

## 🎨 UI Overview

```
┌─────────────────────────┐
│  [Status Banner]        │  ← Green (saved) / Amber (duplicate)
│                         │
│                         │
│       ┌──────┐          │
│       │  QR  │          │  ← Viewfinder frame overlay
│       │Frame │          │
│       └──────┘          │
│                         │
│     Scan QR Code        │  ← Label text
│                         │
│                         │
├─────────────────────────┤
│ Total scans: 42  [📂]   │  ← Bottom bar
└─────────────────────────┘
```

---

## ⚠️ Permissions

| Permission | When Required | Why |
|---|---|---|
| `CAMERA` | Always | QR scanning |
| `WRITE_EXTERNAL_STORAGE` | Android ≤ 9 only | Save to Downloads |
| `READ_EXTERNAL_STORAGE` | Android ≤ 12 only | Read existing file |

Android 10+ uses `Environment.DIRECTORY_DOWNLOADS` without needing storage permission.

---

## 🐛 Troubleshooting

**Gradle sync fails with "Cannot resolve org.apache.poi"**
→ Ensure `mavenCentral()` is in root `build.gradle` repositories.

**App crashes with `MultiDexApplication` error**
→ Ensure `android.name=".QRScannerApplication"` is set in `AndroidManifest.xml`.

**Excel file not found in Downloads**
→ Some devices need Files app → Downloads. Also check the path returned by `excelManager.getExcelFile().absolutePath` in logcat.

**ML Kit not detecting QR**
→ Ensure good lighting. ML Kit barcode model downloads on first use (Wi-Fi recommended for first run if using bundled=false variant).
