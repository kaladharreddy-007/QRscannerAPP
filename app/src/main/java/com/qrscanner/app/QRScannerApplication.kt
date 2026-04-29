package com.qrscanner.app

import androidx.multidex.MultiDexApplication

/**
 * Application class – enables MultiDex (required for Apache POI's large method count).
 */
class QRScannerApplication : MultiDexApplication()
