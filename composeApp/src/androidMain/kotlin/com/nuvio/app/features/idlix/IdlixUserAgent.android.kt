package com.nuvio.app.features.idlix

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

actual fun idlixOsVersionName(): String =
    Build.VERSION.RELEASE?.takeIf { it.isNotBlank() } ?: Build.VERSION.SDK_INT.toString()

/**
 * Menyimpan Context aplikasi untuk deteksi TV, diinisialisasi sekali dari
 * MainActivity. Pola ini meniru storage lain di repo, misalnya AuthStorage.
 */
object IdlixTvState {
    @Volatile
    private var appContext: Context? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    fun isTv(): Boolean =
        appContext?.packageManager?.hasSystemFeature(PackageManager.FEATURE_LEANBACK) == true
}

actual fun idlixIsTvDevice(): Boolean = IdlixTvState.isTv()
