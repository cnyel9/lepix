package com.nuvio.app.features.idlix

import io.ktor.util.date.GMTDate
import io.ktor.util.date.Month
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Satu cookie tersimpan, meniru model StoredCookie aplikasi resmi. */
@Serializable
data class IdlixStoredCookie(
    val name: String,
    val value: String,
    /** Epoch milidetik kedaluwarsa; 0 berarti cookie sesi yang tetap disimpan. */
    val expiresAtMillis: Long = 0L,
    val path: String = "/",
    val secure: Boolean = false,
)

/**
 * Cookie jar persisten meniru StoredCookieJar aplikasi resmi IDLIX: satu
 * jar tunggal untuk SEMUA request ke api.idlixku.com sejak aplikasi start
 * (katalog, homepage, detail, dan jalur putar lewat IdlixApi yang sama),
 * diserialisasi ke IdlixSessionStorage, dan dikirim kembali pada request
 * berikutnya, lintas restart aplikasi. Inilah konteks sesi yang mengikat
 * play-info dan claim; sebelumnya LePix hanya meneruskan did dari respons
 * play-info yang sama dan membuang semua cookie lain.
 *
 * Sejak 0.2.5 jar ini daftar putih persis resmi: hanya 6 nama cookie sesi
 * resmi yang disimpan dan dikirim (has_session, has_access, access_token,
 * refresh_token, refresh_recovery, did). Nama lain dibuang saat tangkapan
 * dan tidak pernah dikirim. Diagnosis login 403 membuktikan jar lama yang
 * menerima nama apa pun meracuni semua request sesudah login, karena
 * respons login adalah respons pertama yang menerbitkan banyak cookie
 * sekaligus dan cookie asing ikut terkirim ke semua endpoint. Pencocokan
 * Path cookie terhadap path request dan atribut Expires kini juga
 * ditegakkan, meniru perilaku jar OkHttp resmi.
 */
object IdlixCookieJar {
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(IdlixStoredCookie.serializer())

    private var loaded = false
    private val cookies = LinkedHashMap<String, IdlixStoredCookie>()

    /**
     * Nama Set-Cookie mentah dari tangkapan terakhir (nama saja, tanpa
     * nilai), termasuk nama yang dibuang daftar putih, untuk Diagnostik.
     * Dipakai IdlixAuth mencatat cookie respons login di halaman Akun.
     */
    var lastCaptureCookieNames: List<String> = emptyList()
        private set

    /** Nama dari tangkapan terakhir yang dibuang karena di luar daftar putih. */
    var lastCaptureDroppedNames: List<String> = emptyList()
        private set

    /**
     * Muat cookie tersimpan sejak aplikasi start (dipanggil MainActivity
     * sesudah IdlixSessionStorage.initialize), supaya jar sudah berisi
     * konteks sesi sebelum request API pertama, bukan baru dimuat malas
     * di tengah request.
     */
    fun initialize() {
        ensureLoaded()
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val raw = runCatching { IdlixSessionStorage.loadCookies() }.getOrNull() ?: return
        val stored = runCatching { json.decodeFromString(listSerializer, raw) }.getOrNull() ?: return
        var droppedForeign = false
        for (cookie in stored) {
            // Jar warisan build sebelum 0.2.5 bisa berisi cookie asing
            // hasil tangkapan tanpa saringan; buang saat muat dan tulis
            // ulang persistensinya supaya racun login 403 tidak selamat
            // dari sekadar naik versi.
            if (cookie.name in ALLOWED_COOKIE_NAMES) {
                cookies[cookie.name] = cookie
            } else {
                droppedForeign = true
            }
        }
        if (droppedForeign) persist()
    }

    private fun persist() {
        val serialized = runCatching {
            json.encodeToString(listSerializer, cookies.values.toList())
        }.getOrNull() ?: return
        runCatching { IdlixSessionStorage.saveCookies(serialized) }
    }

    /** Simpan semua cookie dari header Set-Cookie satu respons API. */
    fun capture(setCookieHeaders: List<String>) {
        // Catat dulu nama mentahnya untuk Diagnostik, sebelum saringan,
        // supaya cookie asing dari respons login tetap terlihat namanya
        // walau sudah dibuang dan tidak pernah disimpan.
        val rawNames = setCookieHeaders.mapNotNull { rawCookieName(it) }
        lastCaptureCookieNames = rawNames
        lastCaptureDroppedNames = rawNames
            .filter { it !in ALLOWED_COOKIE_NAMES }
            .distinct()
        if (setCookieHeaders.isEmpty()) return
        ensureLoaded()
        var changed = false
        for (headerValue in setCookieHeaders) {
            if (captureOne(headerValue)) changed = true
        }
        if (changed) persist()
    }

    /** Nama cookie dari satu header Set-Cookie, null bila tidak terbaca. */
    private fun rawCookieName(headerValue: String): String? {
        val first = headerValue.substringBefore(';').trim()
        val eq = first.indexOf('=')
        if (eq <= 0) return null
        return first.substring(0, eq).trim().takeIf { it.isNotEmpty() }
    }

    private fun captureOne(headerValue: String): Boolean {
        val parts = headerValue.split(';')
        val first = parts.firstOrNull()?.trim().orEmpty()
        val eq = first.indexOf('=')
        if (eq <= 0) return false
        val name = first.substring(0, eq).trim()
        val value = first.substring(eq + 1).trim()
        if (name.isEmpty()) return false

        // Daftar putih resmi: nama di luar 6 cookie sesi resmi dibuang
        // saat tangkapan dan tidak pernah disimpan atau dikirim.
        if (name !in ALLOWED_COOKIE_NAMES) return false

        var maxAgeSeconds: Long? = null
        var expiresAtFromExpires: Long? = null
        var path = "/"
        var secure = false
        for (attribute in parts.drop(1)) {
            val attr = attribute.trim()
            val attrEq = attr.indexOf('=')
            val attrName = if (attrEq >= 0) attr.substring(0, attrEq).trim() else attr
            val attrValue = if (attrEq >= 0) attr.substring(attrEq + 1).trim() else ""
            when (attrName.lowercase()) {
                "max-age" -> maxAgeSeconds = attrValue.toLongOrNull()
                "expires" -> expiresAtFromExpires = parseHttpDateMillis(attrValue)
                "path" -> if (attrValue.isNotEmpty()) path = attrValue
                "secure" -> secure = true
            }
        }

        val now = GMTDate().timestamp
        if (maxAgeSeconds != null && maxAgeSeconds <= 0L) {
            return cookies.remove(name) != null
        }
        // Cookie penghapusan yang hanya memakai Expires lampau (tanpa
        // Max-Age) juga berarti hapus, sejajar perilaku jar resmi. Bila
        // dua duanya ada, Max-Age menang sesuai RFC 6265.
        if (maxAgeSeconds == null && expiresAtFromExpires != null && expiresAtFromExpires <= now) {
            return cookies.remove(name) != null
        }
        val expiresAt = when {
            maxAgeSeconds != null -> now + maxAgeSeconds * 1000L
            expiresAtFromExpires != null -> expiresAtFromExpires
            else -> 0L
        }
        cookies[name] = IdlixStoredCookie(
            name = name,
            value = value,
            expiresAtMillis = expiresAt,
            path = path,
            secure = secure,
        )
        return true
    }

    /**
     * Urai tanggal HTTP atribut Expires (format RFC 1123, RFC 850, dan
     * asctime ditoleransi) menjadi epoch milidetik, null bila tidak
     * terbaca. Pendekatan token: jam menit detik dari pola waktu, bulan
     * dari singkatan nama bulan, hari dan tahun dari token angka lain.
     */
    private fun parseHttpDateMillis(value: String): Long? = runCatching {
        val timeMatch = TIME_REGEX.find(value) ?: return null
        val hour = timeMatch.groupValues[1].toInt()
        val minute = timeMatch.groupValues[2].toInt()
        val second = timeMatch.groupValues[3].toInt()
        val tokens = value.replace(timeMatch.value, " ")
            .split(NON_ALNUM_REGEX)
            .filter { it.isNotEmpty() }
        val monthToken = tokens.firstOrNull { token ->
            token.any { it.isLetter() } &&
                MONTH_BY_ABBREVIATION.containsKey(token.uppercase().take(3))
        } ?: return null
        val month = MONTH_BY_ABBREVIATION.getValue(monthToken.uppercase().take(3))
        val numbers = tokens.mapNotNull { it.toIntOrNull() }
        val yearRaw = numbers.firstOrNull { it >= 1000 }
            ?: numbers.firstOrNull { it > 31 }
            ?: return null
        val year = when {
            yearRaw >= 1000 -> yearRaw
            yearRaw >= 70 -> 1900 + yearRaw
            else -> 2000 + yearRaw
        }
        val day = numbers.firstOrNull { it in 1..31 && it != yearRaw } ?: return null
        GMTDate(second, minute, hour, day, month, year).timestamp
    }.getOrNull()

    /**
     * Pasangan nama=nilai cookie yang masih berlaku, siap jadi header
     * Cookie. Bila requestPath diberikan, hanya cookie yang Path nya
     * cocok dengan path request yang ikut, meniru pencocokan path jar
     * OkHttp resmi (RFC 6265): sama persis, atau awalan yang berakhiran
     * garis miring, atau awalan yang diikuti garis miring pada request.
     * Cookie kedaluwarsa (termasuk dari atribut Expires) tidak dikirim.
     */
    private fun livePairs(requestPath: String? = null): LinkedHashMap<String, String> {
        ensureLoaded()
        val now = GMTDate().timestamp
        val pairs = LinkedHashMap<String, String>()
        for (cookie in cookies.values) {
            if (cookie.name !in ALLOWED_COOKIE_NAMES) continue
            if (cookie.expiresAtMillis != 0L && cookie.expiresAtMillis <= now) continue
            if (requestPath != null && !pathMatches(cookie.path, requestPath)) continue
            pairs[cookie.name] = cookie.value
        }
        return pairs
    }

    private fun pathMatches(cookiePath: String, requestPath: String): Boolean {
        if (requestPath == cookiePath) return true
        if (!requestPath.startsWith(cookiePath)) return false
        if (cookiePath.endsWith("/")) return true
        return requestPath.getOrNull(cookiePath.length) == '/'
    }

    fun cookieHeader(requestPath: String? = null): String? {
        val pairs = livePairs(requestPath)
        if (pairs.isEmpty()) return null
        return pairs.entries.joinToString("; ") { (name, value) -> "$name=$value" }
    }

    /**
     * Gabung cookie jar dengan header Cookie eksplisit dari pemanggil
     * (misalnya did dari respons play-info di IdlixRepository): pasangan
     * eksplisit menang untuk nama yang sama.
     */
    fun mergedCookieHeader(explicitCookie: String?, requestPath: String? = null): String? {
        val pairs = livePairs(requestPath)
        if (!explicitCookie.isNullOrBlank()) {
            for (part in explicitCookie.split(';')) {
                val trimmed = part.trim()
                val eq = trimmed.indexOf('=')
                if (eq <= 0) continue
                val name = trimmed.substring(0, eq).trim()
                val value = trimmed.substring(eq + 1).trim()
                if (name.isNotEmpty()) pairs[name] = value
            }
        }
        if (pairs.isEmpty()) return null
        return pairs.entries.joinToString("; ") { (name, value) -> "$name=$value" }
    }

    /** Nilai satu cookie yang masih berlaku menurut nama, null bila tidak ada. */
    fun cookieValue(name: String): String? = livePairs()[name]

    /**
     * Buang cookie sesi login (sesuai daftar nama cookie sesi resmi) dari
     * jar dan persistensinya, dipakai saat Keluar. Cookie did dipertahankan
     * karena ia identitas perangkat, bukan sesi login.
     */
    fun removeSessionCookies() {
        ensureLoaded()
        var changed = false
        for (name in SESSION_COOKIE_NAMES) {
            if (cookies.remove(name) != null) changed = true
        }
        if (changed) persist()
    }

    /** Jumlah cookie tersimpan, untuk Diagnostik. */
    fun count(): Int {
        ensureLoaded()
        return cookies.size
    }

    /** Nama cookie yang masih berlaku, untuk Diagnostik (nama saja, tanpa nilai). */
    fun cookieNames(): List<String> = livePairs().keys.toList()

    // Nama cookie sesi persis seperti set kunci sesi aplikasi resmi
    // (kelas sesi di DEX), di luar did yang dipertahankan.
    private val SESSION_COOKIE_NAMES = listOf(
        "access_token",
        "refresh_token",
        "refresh_recovery",
        "has_session",
        "has_access",
    )

    /**
     * Daftar putih StoredCookieJar resmi (bukti REA findings 03): hanya
     * 6 nama ini yang dipersistensi dan dikirim untuk domain IDLIX. Nama
     * lain dari Set-Cookie respons mana pun dibuang saat tangkapan.
     */
    private val ALLOWED_COOKIE_NAMES = setOf(
        "has_session",
        "has_access",
        "access_token",
        "refresh_token",
        "refresh_recovery",
        "did",
    )

    private val TIME_REGEX = Regex("""(\d{1,2}):(\d{2}):(\d{2})""")
    private val NON_ALNUM_REGEX = Regex("[^A-Za-z0-9]+")

    private val MONTH_BY_ABBREVIATION = mapOf(
        "JAN" to Month.JANUARY,
        "FEB" to Month.FEBRUARY,
        "MAR" to Month.MARCH,
        "APR" to Month.APRIL,
        "MAY" to Month.MAY,
        "JUN" to Month.JUNE,
        "JUL" to Month.JULY,
        "AUG" to Month.AUGUST,
        "SEP" to Month.SEPTEMBER,
        "OCT" to Month.OCTOBER,
        "NOV" to Month.NOVEMBER,
        "DEC" to Month.DECEMBER,
    )
}
