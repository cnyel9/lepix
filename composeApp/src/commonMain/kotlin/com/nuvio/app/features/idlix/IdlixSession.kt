package com.nuvio.app.features.idlix

/**
 * Identitas sesi IDLIX, meniru klien resmi 0.1.58 sesudah bedah
 * diagnosis-verifikasi-putar dan spek-login-idlix: TIDAK ada bootstrap
 * auth/refresh sebelum putar untuk tamu. Instalasi baru resmi langsung
 * berstatus tamu tanpa panggilan jaringan wajib.
 *
 * Sejak 0.2.3 LePix punya login IDLIX asli (Pengaturan, halaman Akun):
 * server mengirim access token dan refresh token sebagai cookie sesi
 * (access_token, refresh_token) pada respons POST auth/login, persis
 * cara resmi. Token disimpan persisten di IdlixSessionStorage sebagai
 * salinan eksplisit untuk status UI dan pemicu refresh, sementara cookie
 * aslinya tetap hidup di IdlixCookieJar dan ikut terkirim pada semua
 * request API; header Authorization tidak pernah dikirim, persis resmi.
 * Refresh berjalan cookie-driven lewat POST auth/refresh dari IdlixApi
 * saat respons 401, bukan bootstrap.
 */
object IdlixSession {
    private var loaded = false
    private var cachedAccessToken: String? = null
    private var cachedRefreshToken: String? = null
    private var cachedAccountLabel: String? = null

    /**
     * Nama Set-Cookie yang ditangkap dari respons login terakhir (nama
     * saja, tanpa nilai), dicatat IdlixAuth saat login untuk Diagnostik
     * dan halaman Akun: cookie di luar daftar putih yang menjadi pelaku
     * penolakan server terlihat langsung.
     */
    var lastLoginSetCookieNames: List<String> = emptyList()
        private set

    /** Nama dari respons login terakhir yang dibuang daftar putih jar. */
    var lastLoginDroppedCookieNames: List<String> = emptyList()
        private set

    fun recordLoginSetCookies(names: List<String>, droppedNames: List<String>) {
        lastLoginSetCookieNames = names
        lastLoginDroppedCookieNames = droppedNames
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        cachedAccessToken = runCatching { IdlixSessionStorage.loadAccessToken() }.getOrNull()
        cachedRefreshToken = runCatching { IdlixSessionStorage.loadRefreshToken() }.getOrNull()
        cachedAccountLabel = runCatching { IdlixSessionStorage.loadAccountLabel() }.getOrNull()
    }

    /** Access token sesi aktif, null bila belum login. */
    val accessToken: String?
        get() {
            ensureLoaded()
            return cachedAccessToken
        }

    /** Refresh token sesi aktif, null bila belum login. */
    val refreshToken: String?
        get() {
            ensureLoaded()
            return cachedRefreshToken
        }

    /** Label akun yang ditampilkan UI (email atau nama pengguna), null bila belum login. */
    val accountLabel: String?
        get() {
            ensureLoaded()
            return cachedAccountLabel
        }

    val isLoggedIn: Boolean
        get() = accessToken != null

    /**
     * Simpan hasil login atau refresh: token yang null dipertahankan apa
     * adanya supaya refresh yang hanya memutar access token tidak
     * menghapus refresh token lama.
     */
    fun saveSession(accessToken: String?, refreshToken: String?, accountLabel: String? = null) {
        ensureLoaded()
        if (!accessToken.isNullOrBlank()) {
            cachedAccessToken = accessToken
            runCatching { IdlixSessionStorage.saveAccessToken(accessToken) }
        }
        if (!refreshToken.isNullOrBlank()) {
            cachedRefreshToken = refreshToken
            runCatching { IdlixSessionStorage.saveRefreshToken(refreshToken) }
        }
        if (!accountLabel.isNullOrBlank()) {
            cachedAccountLabel = accountLabel
            runCatching { IdlixSessionStorage.saveAccountLabel(accountLabel) }
        }
    }

    /**
     * Sinkronkan token dari cookie jar sesudah login atau refresh: server
     * memutar token lewat Set-Cookie, jar menangkapnya, dan salinan
     * eksplisit di sini mengikuti nilai cookie terbaru.
     */
    fun syncTokensFromCookieJar() {
        val access = IdlixCookieJar.cookieValue("access_token")
        val refresh = IdlixCookieJar.cookieValue("refresh_token")
        if (access != null || refresh != null) {
            saveSession(accessToken = access, refreshToken = refresh)
        }
    }

    /** Keluar: hapus token, label akun, dan cookie sesi. Cookie did tetap. */
    fun clearSession() {
        ensureLoaded()
        cachedAccessToken = null
        cachedRefreshToken = null
        cachedAccountLabel = null
        lastLoginSetCookieNames = emptyList()
        lastLoginDroppedCookieNames = emptyList()
        runCatching { IdlixSessionStorage.saveAccessToken(null) }
        runCatching { IdlixSessionStorage.saveRefreshToken(null) }
        runCatching { IdlixSessionStorage.saveAccountLabel(null) }
        IdlixCookieJar.removeSessionCookies()
    }

    /**
     * Baris identitas sesi untuk jejak Diagnostik: status sesi (Tamu atau
     * Masuk sebagai label akun), status X-Idlix-Device, dan jumlah serta
     * nama cookie dalam jar (nama saja, nilai tidak pernah dicetak).
     * Baris Authorization lama dibuang karena sesi resmi murni cookie dan
     * LePix tidak lagi mengirim Bearer sama sekali.
     */
    fun identityLines(): List<String> {
        val cookieNames = IdlixCookieJar.cookieNames()
        val sessionLine = if (isLoggedIn) {
            "sesi -> Masuk sebagai ${accountLabel ?: "akun tanpa label"}"
        } else {
            "sesi -> Tamu (tanpa bootstrap, klien resmi tidak memanggil auth/refresh sebelum putar)"
        }
        val lines = mutableListOf(
            sessionLine,
            "identitas -> X-Idlix-Device ${if (IdlixApi.deviceIdHeader() != null) "terpasang" else "tidak terpasang"}, " +
                "cookie jar ${IdlixCookieJar.count()} cookie" +
                (if (cookieNames.isEmpty()) "" else " (${cookieNames.joinToString(", ")})"),
        )
        if (lastLoginSetCookieNames.isNotEmpty() || lastLoginDroppedCookieNames.isNotEmpty()) {
            lines += "login -> Set-Cookie tertangkap: " +
                if (lastLoginSetCookieNames.isEmpty()) {
                    "tidak ada"
                } else {
                    lastLoginSetCookieNames.joinToString(", ")
                }
            if (lastLoginDroppedCookieNames.isNotEmpty()) {
                lines += "login -> dibuang di luar daftar putih: " +
                    lastLoginDroppedCookieNames.joinToString(", ")
            }
        }
        return lines
    }
}
