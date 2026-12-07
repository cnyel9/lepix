package com.nuvio.app.features.idlix

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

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

    /** android_id perangkat, persis sumber header X-Idlix-Device resmi. */
    fun deviceId(): String =
        runCatching {
            appContext?.contentResolver?.let { resolver ->
                Settings.Secure.getString(resolver, Settings.Secure.ANDROID_ID)
            }
        }.getOrNull()?.trim().orEmpty()
}

actual fun idlixIsTvDevice(): Boolean = IdlixTvState.isTv()

actual fun idlixDeviceId(): String = IdlixTvState.deviceId()
