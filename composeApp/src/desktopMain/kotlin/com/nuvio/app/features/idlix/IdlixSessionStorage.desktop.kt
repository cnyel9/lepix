package com.nuvio.app.features.idlix

import java.util.prefs.Preferences

actual object IdlixSessionStorage {
    private const val KEY_COOKIES = "cookies"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_ACCOUNT_LABEL = "account_label"
    private const val KEY_BOOTSTRAP_RECORD = "bootstrap_record"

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

    actual fun loadRefreshToken(): String? = prefs.get(KEY_REFRESH_TOKEN, null)

    actual fun saveRefreshToken(token: String?) {
        if (token.isNullOrBlank()) {
            prefs.remove(KEY_REFRESH_TOKEN)
        } else {
            prefs.put(KEY_REFRESH_TOKEN, token)
        }
    }

    actual fun loadAccountLabel(): String? = prefs.get(KEY_ACCOUNT_LABEL, null)

    actual fun saveAccountLabel(label: String?) {
        if (label.isNullOrBlank()) {
            prefs.remove(KEY_ACCOUNT_LABEL)
        } else {
            prefs.put(KEY_ACCOUNT_LABEL, label)
        }
    }

    actual fun loadBootstrapRecord(): String? = prefs.get(KEY_BOOTSTRAP_RECORD, null)

    actual fun saveBootstrapRecord(record: String?) {
        if (record.isNullOrBlank()) {
            prefs.remove(KEY_BOOTSTRAP_RECORD)
        } else {
            prefs.put(KEY_BOOTSTRAP_RECORD, record)
        }
    }
}
