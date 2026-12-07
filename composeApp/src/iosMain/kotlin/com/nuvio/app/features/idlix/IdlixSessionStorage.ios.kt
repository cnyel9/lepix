package com.nuvio.app.features.idlix

import platform.Foundation.NSUserDefaults

actual object IdlixSessionStorage {
    private const val KEY_COOKIES = "lepix_idlix_cookies"
    private const val KEY_ACCESS_TOKEN = "lepix_idlix_access_token"

    actual fun loadCookies(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(KEY_COOKIES)

    actual fun saveCookies(serialized: String) {
        NSUserDefaults.standardUserDefaults.setObject(serialized, forKey = KEY_COOKIES)
    }

    actual fun loadAccessToken(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(KEY_ACCESS_TOKEN)

    actual fun saveAccessToken(token: String?) {
        if (token.isNullOrBlank()) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(KEY_ACCESS_TOKEN)
        } else {
            NSUserDefaults.standardUserDefaults.setObject(token, forKey = KEY_ACCESS_TOKEN)
        }
    }
}
