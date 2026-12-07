package com.nuvio.app.features.idlix

import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull

/**
 * Sesi tamu IDLIX. Aplikasi resmi memegang konteks sesi jauh sebelum
 * play-info dipanggil: penyegaran discovery menjalankan bootstrap
 * auth/refresh varian bootstrap lalu auth/me (yang membaca did), dan cookie
 * hasilnya tinggal di cookie jar persisten. LePix meniru urutan itu di sini:
 * bootstrap berjalan sekali per proses sebelum play-info pertama, token
 * akses yang dihasilkan (bila ada) disimpan persisten dan dipasang sebagai
 * Authorization oleh IdlixApi. Kegagalan bootstrap TIDAK pernah menggagalkan
 * putar; alur lanjut tanpa Authorization, persis batas buktinya.
 */
object IdlixSession {
    private var bootstrapDone = false
    private var tokenLoaded = false
    private var cachedToken: String? = null

    /** Access token sesi aktif (dari bootstrap atau penyimpanan), null bila tidak ada. */
    val accessToken: String?
        get() {
            if (!tokenLoaded) {
                tokenLoaded = true
                cachedToken = runCatching { IdlixSessionStorage.loadAccessToken() }.getOrNull()
            }
            return cachedToken
        }

    private fun updateAccessToken(token: String?) {
        if (token.isNullOrBlank()) return
        cachedToken = token
        tokenLoaded = true
        runCatching { IdlixSessionStorage.saveAccessToken(token) }
    }

    private fun JsonObject.tokenField(): String? {
        for (key in listOf("access_token", "accessToken", "token")) {
            val value = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
            if (!value.isNullOrBlank()) return value
        }
        for (key in listOf("data", "session", "user")) {
            val nested = this[key] as? JsonObject ?: continue
            val value = nested.tokenField()
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    /**
     * Jalankan bootstrap sesi tamu satu kali per proses. Semua pengecualian
     * ditelan (kecuali CancellationException) dan dilaporkan lewat onStep
     * supaya Diagnostik bisa menampilkannya sebagai tahap.
     */
    suspend fun ensureBootstrapped(api: IdlixApi, onStep: (String) -> Unit = {}) {
        if (bootstrapDone) {
            onStep("bootstrap -> sudah dilakukan sesi ini")
            return
        }
        bootstrapDone = true

        // Tahap 1: auth/refresh varian bootstrap, meniru penyegaran
        // discovery resmi (auth/refresh?bootstrap=0). POST lebih dulu,
        // cadangan GET bila POST ditolak.
        var refreshOk = false
        try {
            val res = api.request(
                endpoint = "/auth/refresh?bootstrap=0",
                method = HttpMethod.Post,
                headers = mapOf("Content-Type" to "application/json"),
                body = "{}",
            )
            api.parseJsonObject(res.body)?.tokenField()?.let { updateAccessToken(it) }
            refreshOk = true
            onStep("bootstrap -> auth/refresh?bootstrap=0 ok")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            try {
                val res = api.request("/auth/refresh?bootstrap=0")
                api.parseJsonObject(res.body)?.tokenField()?.let { updateAccessToken(it) }
                refreshOk = true
                onStep("bootstrap -> auth/refresh?bootstrap=0 ok (GET)")
            } catch (e2: CancellationException) {
                throw e2
            } catch (e2: Throwable) {
                onStep("bootstrap -> auth/refresh gagal, lanjut tanpa sesi")
            }
        }

        // Tahap 2: auth/me membaca did dan konteks sesi ke cookie jar
        // (Set-Cookie respons ditangkap IdlixApi ke IdlixCookieJar).
        try {
            val res = api.request("/auth/me")
            api.parseJsonObject(res.body)?.tokenField()?.let { updateAccessToken(it) }
            onStep("bootstrap -> auth/me ok")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            onStep("bootstrap -> auth/me gagal, lanjut tanpa sesi")
        }

        onStep(
            "bootstrap -> selesai (refresh ${if (refreshOk) "ok" else "gagal"}, " +
                "Authorization ${if (accessToken != null) "terpasang" else "tidak ada"})",
        )
    }
}
