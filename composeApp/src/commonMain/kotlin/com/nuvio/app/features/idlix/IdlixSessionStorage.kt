package com.nuvio.app.features.idlix

/**
 * Penyimpanan persisten sesi IDLIX: cookie jar (terserialisasi) dan access
 * token sesi bila ada. Pola expect/actual sama seperti AuthStorage:
 * SharedPreferences di Android (diinisialisasi dari MainActivity),
 * NSUserDefaults di iOS, Preferences di desktop. Semua fungsi aman dipanggil
 * sebelum inisialisasi: load mengembalikan null dan save diabaikan.
 */
internal expect object IdlixSessionStorage {
    fun loadCookies(): String?
    fun saveCookies(serialized: String)
    fun loadAccessToken(): String?
    fun saveAccessToken(token: String?)
    fun loadRefreshToken(): String?
    fun saveRefreshToken(token: String?)
    fun loadAccountLabel(): String?
    fun saveAccountLabel(label: String?)
    fun loadBootstrapRecord(): String?
    fun saveBootstrapRecord(record: String?)
}
