package com.nuvio.app.features.idlix

import android.content.Context
import android.content.SharedPreferences

actual object IdlixSessionStorage {
    private const val PREFS_NAME = "lepix_idlix_session"
    private const val KEY_COOKIES = "cookies"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_ACCOUNT_LABEL = "account_label"
    private const val KEY_BOOTSTRAP_RECORD = "bootstrap_record"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    actual fun loadCookies(): String? =
        preferences?.getString(KEY_COOKIES, null)

    actual fun saveCookies(serialized: String) {
        preferences?.edit()?.putString(KEY_COOKIES, serialized)?.apply()
    }

    actual fun loadAccessToken(): String? =
        preferences?.getString(KEY_ACCESS_TOKEN, null)

    actual fun saveAccessToken(token: String?) {
        val editor = preferences?.edit() ?: return
        if (token.isNullOrBlank()) {
            editor.remove(KEY_ACCESS_TOKEN)
        } else {
            editor.putString(KEY_ACCESS_TOKEN, token)
        }
        editor.apply()
    }

    actual fun loadRefreshToken(): String? =
        preferences?.getString(KEY_REFRESH_TOKEN, null)

    actual fun saveRefreshToken(token: String?) {
        val editor = preferences?.edit() ?: return
        if (token.isNullOrBlank()) {
            editor.remove(KEY_REFRESH_TOKEN)
        } else {
            editor.putString(KEY_REFRESH_TOKEN, token)
        }
        editor.apply()
    }

    actual fun loadAccountLabel(): String? =
        preferences?.getString(KEY_ACCOUNT_LABEL, null)

    actual fun saveAccountLabel(label: String?) {
        val editor = preferences?.edit() ?: return
        if (label.isNullOrBlank()) {
            editor.remove(KEY_ACCOUNT_LABEL)
        } else {
            editor.putString(KEY_ACCOUNT_LABEL, label)
        }
        editor.apply()
    }

    actual fun loadBootstrapRecord(): String? =
        preferences?.getString(KEY_BOOTSTRAP_RECORD, null)

    actual fun saveBootstrapRecord(record: String?) {
        val editor = preferences?.edit() ?: return
        if (record.isNullOrBlank()) {
            editor.remove(KEY_BOOTSTRAP_RECORD)
        } else {
            editor.putString(KEY_BOOTSTRAP_RECORD, record)
        }
        editor.apply()
    }
}
