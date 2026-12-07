package com.nuvio.app.features.idlix

import io.ktor.http.HttpMethod
import io.ktor.util.date.GMTDate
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
 *
 * Setiap larian bootstrap dicatat persisten (status HTTP dan potongan isi
 * tiap tahap, nilai token tidak pernah dicatat) supaya Diagnostik bisa
 * menampilkan hasil bootstrap terakhir walau ia berjalan saat percobaan
 * putar biasa, bukan dari tombol Diagnostik.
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

    // ---------- catatan bootstrap persisten ----------

    /**
     * Baris tahap bootstrap terakhir yang tersimpan persisten, kosong bila
     * belum pernah ada larian bootstrap yang tercatat. Baris pertama catatan
     * mentahnya adalah cap waktu epoch milidetik dan tidak ikut dikembalikan.
     */
    fun lastBootstrapRecordLines(): List<String> {
        val raw = runCatching { IdlixSessionStorage.loadBootstrapRecord() }.getOrNull()
            ?: return emptyList()
        val lines = raw.split('\n')
        return if (lines.size > 1) lines.drop(1).filter { it.isNotBlank() } else emptyList()
    }

    private fun saveBootstrapRecord(lines: List<String>) {
        if (lines.isEmpty()) return
        val raw = (listOf(GMTDate().timestamp.toString()) + lines).joinToString("\n")
        runCatching { IdlixSessionStorage.saveBootstrapRecord(raw) }
    }

    // ---------- bootstrap ----------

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
        performBootstrap(api, onStep)
    }

    /**
     * Jalankan bootstrap SEGAR untuk Diagnostik: tanda sudah bootstrap
     * diabaikan, kedua tahap benar benar dipanggil ulang dan hasil tiap
     * tahap dicetak. Hanya dipakai jalur Diagnostik; jalur putar normal
     * tetap memakai ensureBootstrapped.
     */
    suspend fun runFreshBootstrap(api: IdlixApi, onStep: (String) -> Unit = {}) {
        performBootstrap(api, onStep)
    }

    private suspend fun performBootstrap(api: IdlixApi, onStep: (String) -> Unit) {
        bootstrapDone = true
        val lines = mutableListOf<String>()
        val emit: (String) -> Unit = { line ->
            lines += line
            onStep(line)
        }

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
            val token = api.parseJsonObject(res.body)?.tokenField()
            token?.let { updateAccessToken(it) }
            refreshOk = true
            emit("bootstrap -> POST auth/refresh?bootstrap=0 -> HTTP ${res.status}: ${idlixTraceSnippet(res.body)}")
            emit("bootstrap -> access token dari refresh: ${if (token != null) "ditemukan" else "tidak ditemukan"}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is IdlixHttpException) {
                emit("bootstrap -> POST auth/refresh?bootstrap=0 -> HTTP ${e.status}: ${idlixTraceSnippet(e.body)}")
            } else {
                emit("bootstrap -> POST auth/refresh?bootstrap=0 gagal (${shortError(e)})")
            }
            try {
                val res = api.request("/auth/refresh?bootstrap=0")
                val token = api.parseJsonObject(res.body)?.tokenField()
                token?.let { updateAccessToken(it) }
                refreshOk = true
                emit("bootstrap -> GET auth/refresh?bootstrap=0 -> HTTP ${res.status}: ${idlixTraceSnippet(res.body)}")
                emit("bootstrap -> access token dari refresh (GET): ${if (token != null) "ditemukan" else "tidak ditemukan"}")
            } catch (e2: CancellationException) {
                throw e2
            } catch (e2: IdlixHttpException) {
                emit("bootstrap -> GET auth/refresh?bootstrap=0 -> HTTP ${e2.status}: ${idlixTraceSnippet(e2.body)}")
                emit("bootstrap -> auth/refresh gagal, lanjut tanpa sesi")
            } catch (e2: Throwable) {
                emit("bootstrap -> auth/refresh gagal (${shortError(e2)}), lanjut tanpa sesi")
            }
        }

        // Tahap 2: auth/me membaca did dan konteks sesi ke cookie jar
        // (Set-Cookie respons ditangkap IdlixApi ke IdlixCookieJar).
        try {
            val res = api.request("/auth/me")
            val token = api.parseJsonObject(res.body)?.tokenField()
            token?.let { updateAccessToken(it) }
            emit("bootstrap -> GET auth/me -> HTTP ${res.status}: ${idlixTraceSnippet(res.body)}")
            emit("bootstrap -> access token dari auth/me: ${if (token != null) "ditemukan" else "tidak ditemukan"}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: IdlixHttpException) {
            emit("bootstrap -> GET auth/me -> HTTP ${e.status}: ${idlixTraceSnippet(e.body)}")
        } catch (e: Throwable) {
            emit("bootstrap -> auth/me gagal (${shortError(e)}), lanjut tanpa sesi")
        }

        val cookieNames = IdlixCookieJar.cookieNames()
        emit(
            "bootstrap -> cookie tersimpan: " +
                if (cookieNames.isEmpty()) "tidak ada" else cookieNames.joinToString(", "),
        )
        emit(
            "bootstrap -> selesai (refresh ${if (refreshOk) "ok" else "gagal"}, " +
                "Authorization ${if (accessToken != null) "terpasang" else "tidak ada"})",
        )
        saveBootstrapRecord(lines)
    }

    private fun shortError(error: Throwable): String {
        val name = error::class.simpleName ?: "Error"
        val message = error.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        return if (message.isEmpty()) name else "$name: ${message.take(120)}"
    }
}
