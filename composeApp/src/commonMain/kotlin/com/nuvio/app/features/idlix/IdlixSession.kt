package com.nuvio.app.features.idlix

/**
 * Identitas sesi IDLIX, meniru klien resmi 0.1.58 sesudah bedah
 * diagnosis-verifikasi-putar: TIDAK ada bootstrap auth/refresh sebelum
 * putar. Instalasi baru resmi langsung berstatus tamu tanpa panggilan
 * jaringan wajib, repository putar resmi tidak memeriksa login sama
 * sekali, dan syarat claim satu satunya adalah gateToken dari play-info.
 * Bootstrap auth/refresh?bootstrap=0 yang dulu dicoba LePix terbukti
 * bukan tahap resmi (server menjawab 401 REFRESH_TERMINAL karena memang
 * tidak ada jejak sesi, dan itu wajar), jadi ia dicabut dari jalur putar
 * maupun Diagnostik.
 *
 * Konteks sesi yang benar benar dipakai resmi hanya tiga: User-Agent
 * dinamis, header X-Idlix-Device, dan cookie dari IdlixCookieJar
 * persisten yang aktif sejak aplikasi start. Authorization hanya ada
 * bila pengguna login di aplikasi resmi; LePix tidak punya login, jadi
 * token hanya dibaca dari penyimpanan lama bila pernah ada, tidak pernah
 * dibuat lewat bootstrap.
 */
object IdlixSession {
    private var tokenLoaded = false
    private var cachedToken: String? = null

    /** Access token sesi aktif (warisan penyimpanan lama), null bila tidak ada. */
    val accessToken: String?
        get() {
            if (!tokenLoaded) {
                tokenLoaded = true
                cachedToken = runCatching { IdlixSessionStorage.loadAccessToken() }.getOrNull()
            }
            return cachedToken
        }

    /**
     * Baris identitas sesi untuk jejak Diagnostik, pengganti tahap
     * bootstrap yang dicabut: status X-Idlix-Device, jumlah dan nama
     * cookie dalam jar (nama saja, nilai tidak pernah dicetak), dan
     * status Authorization.
     */
    fun identityLines(): List<String> {
        val cookieNames = IdlixCookieJar.cookieNames()
        return listOf(
            "sesi -> tamu tanpa bootstrap (klien resmi tidak memanggil auth/refresh sebelum putar)",
            "identitas -> X-Idlix-Device ${if (IdlixApi.deviceIdHeader() != null) "terpasang" else "tidak terpasang"}, " +
                "cookie jar ${IdlixCookieJar.count()} cookie" +
                (if (cookieNames.isEmpty()) "" else " (${cookieNames.joinToString(", ")})"),
            "identitas -> Authorization ${if (accessToken != null) "terpasang" else "tidak ada"}",
        )
    }
}
