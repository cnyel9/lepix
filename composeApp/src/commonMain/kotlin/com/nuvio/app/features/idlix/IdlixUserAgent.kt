package com.nuvio.app.features.idlix

/** Nama versi OS perangkat, misalnya versi rilis Android dari Build.VERSION.RELEASE. */
expect fun idlixOsVersionName(): String

/** True bila perangkat adalah TV (leanback), false untuk perangkat lain. */
expect fun idlixIsTvDevice(): Boolean

/**
 * Identitas perangkat untuk header X-Idlix-Device: android_id dari
 * Settings.Secure di Android. String kosong bila tidak tersedia di platform
 * atau belum terinisialisasi; header hanya dipasang bila nilainya lolos
 * validasi pola resmi di IdlixApi.
 */
expect fun idlixDeviceId(): String

/**
 * Membangun User-Agent meniru pola resmi aplikasi IDLIX:
 * "IDLIX-Android/<versionName> (<versionCode>) Android/<osVersion>"
 * dengan akhiran " TV" bila perangkat adalah TV.
 */
object IdlixUserAgent {
    fun build(): String {
        val base = "IDLIX-Android/${IdlixConfig.APP_VERSION_NAME} " +
            "(${IdlixConfig.APP_VERSION_CODE}) Android/${idlixOsVersionName()}"
        return if (idlixIsTvDevice()) "$base TV" else base
    }
}
