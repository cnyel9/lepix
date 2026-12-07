package com.nuvio.app.features.idlix

actual fun idlixOsVersionName(): String = System.getProperty("os.version") ?: "Desktop"

actual fun idlixIsTvDevice(): Boolean = false

actual fun idlixDeviceId(): String = ""
