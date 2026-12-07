package com.nuvio.app.features.idlix

import java.util.prefs.Preferences

actual object IdlixSessionStorage {
    private const val KEY_COOKIES = "cookies"
    private const val KEY_ACCESS_TOKEN = "access_token"

    private val prefs: Preferences
        get() = Preferences.userRoot().node("com/lepix/idlix/session")

    actual fun loadCookies(): String? = prefs.get(KEY_COOKIES, null)

    actual fun saveCookies(serialized: String) {
        prefs.put(KEY_COOKIES, serialized)
    }

    actual fun loadAccessToken(): String? = prefs.get(KEY_ACCESS_TOKEN, null)

    actual fun saveAccessToken(token: String?) {
        if (token.isNullOrBlank()) {
            prefs.remove(KEY_ACCESS_TOKEN)
        } else {
            prefs.put(KEY_ACCESS_TOKEN, token)
        }
    }
}
