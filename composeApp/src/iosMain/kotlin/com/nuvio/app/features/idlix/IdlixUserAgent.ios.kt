package com.nuvio.app.features.idlix

import platform.UIKit.UIDevice

actual fun idlixOsVersionName(): String = UIDevice.currentDevice.systemVersion

actual fun idlixIsTvDevice(): Boolean = false
