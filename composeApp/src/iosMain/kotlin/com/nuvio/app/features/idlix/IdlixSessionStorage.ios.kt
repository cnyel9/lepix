package com.nuvio.app.features.idlix

import platform.Foundation.NSUserDefaults

actual object IdlixSessionStorage {
    private const val KEY_COOKIES = "lepix_idlix_cookies"
    private const val KEY_ACCESS_TOKEN = "lepix_idlix_access_token"
    private const val KEY_REFRESH_TOKEN = "lepix_idlix_refresh_token"
    private const val KEY_ACCOUNT_LABEL = "lepix_idlix_account_label"
    private const val KEY_BOOTSTRAP_RECORD = "lepix_idlix_bootstrap_record"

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

    actual fun loadRefreshToken(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(KEY_REFRESH_TOKEN)

    actual fun saveRefreshToken(token: String?) {
        if (token.isNullOrBlank()) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(KEY_REFRESH_TOKEN)
        } else {
            NSUserDefaults.standardUserDefaults.setObject(token, forKey = KEY_REFRESH_TOKEN)
        }
    }

    actual fun loadAccountLabel(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(KEY_ACCOUNT_LABEL)

    actual fun saveAccountLabel(label: String?) {
        if (label.isNullOrBlank()) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(KEY_ACCOUNT_LABEL)
        } else {
            NSUserDefaults.standardUserDefaults.setObject(label, forKey = KEY_ACCOUNT_LABEL)
        }
    }

    actual fun loadBootstrapRecord(): String? =
        NSUserDefaults.standardUserDefaults.stringForKey(KEY_BOOTSTRAP_RECORD)

    actual fun saveBootstrapRecord(record: String?) {
        if (record.isNullOrBlank()) {
            NSUserDefaults.standardUserDefaults.removeObjectForKey(KEY_BOOTSTRAP_RECORD)
        } else {
            NSUserDefaults.standardUserDefaults.setObject(record, forKey = KEY_BOOTSTRAP_RECORD)
        }
    }
}
