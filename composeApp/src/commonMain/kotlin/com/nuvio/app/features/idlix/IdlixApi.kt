package com.nuvio.app.features.idlix

import com.nuvio.app.core.network.createApiHttpClient
import com.nuvio.app.core.network.readBoundedResponseBody
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.http.contentLength
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Konfigurasi IDLIX. Pada gist, ORIGIN_URL tertanam sebagai konstanta z2;
 * di sini nilainya menjadi config (bawaan z3 sesuai domain IDLIX sekarang)
 * supaya ganti domain cukup mengubah config, bukan kode. BASE_URL
 * mengikuti gist persis; User-Agent dibangun dinamis oleh IdlixUserAgent
 * meniru pola aplikasi IDLIX resmi.
 */
object IdlixConfig {
    const val BASE_URL = "https://api.idlixku.com/api"

    // Versi aplikasi IDLIX resmi yang ditiru untuk User-Agent.
    const val APP_VERSION_NAME = "0.1.58"
    const val APP_VERSION_CODE = 59
    const val DEFAULT_ORIGIN = "https://z3.idlixku.com"

    /** Origin aktif untuk header Origin/Referer pada proxyHeaders pemain. */
    var origin: String = DEFAULT_ORIGIN
}

class IdlixException(message: String) : Exception(message)

class IdlixHttpException(val status: Int, val body: String) :
    Exception("IDLIX HTTP $status")

/** Respons mentah satu panggilan, padanan hasil fungsi request() pada gist. */
data class IdlixRawResponse(
    val status: Int,
    val body: String,
    /** Cookie sesi dalam bentuk "did=..." atau string kosong, seperti gist. */
    val didCookie: String,
)

/**
 * Lapisan transport IDLIX di atas stack HTTP repo (Ktor lewat
 * createApiHttpClient, OkHttp di Android dan Darwin di iOS, timeout 30 detik
 * dari factory repo). Di lapisan inilah, dan hanya di sini, perilaku gist
 * diperkuat: status HTTP dicek (gist tidak mengecek) dan ada retry sederhana
 * untuk galat jaringan dan 5xx. Urutan dan isi request tidak berubah.
 */
class IdlixApi(
    private val client: HttpClient = createApiHttpClient(),
) {
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        // Null eksplisit pada field berdefault (genres, cast, seasons, dan
        // sejenisnya di payload detail) tidak boleh menggagalkan decode
        // seluruh respons; samakan dengan Json pemetaan di IdlixMetaMapping.
        coerceInputValues = true
    }

    suspend fun request(
        endpoint: String,
        method: HttpMethod = HttpMethod.Get,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
    ): IdlixRawResponse {
        val url = if (endpoint.startsWith("http")) {
            endpoint
        } else {
            IdlixConfig.BASE_URL + if (endpoint.startsWith("/")) endpoint else "/$endpoint"
        }
        return executeWithRetry {
            executeOnce(url, method, headers, body)
        }
    }

    /** Seperti request() gist: body diurai ke JSON, gagal urai menjadi null. */
    suspend fun requestJson(
        endpoint: String,
        method: HttpMethod = HttpMethod.Get,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
    ): JsonObject? {
        val raw = request(endpoint, method, headers, body)
        return parseJsonObject(raw.body)
    }

    fun parseJsonObject(text: String): JsonObject? =
        runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    private suspend fun executeOnce(
        url: String,
        method: HttpMethod,
        headers: Map<String, String>,
        body: String?,
    ): IdlixRawResponse =
        client.prepareRequest(url) {
            this.method = method
            header("User-Agent", IdlixUserAgent.build())
            header("Accept", "application/json")
            headers.forEach { (name, value) -> header(name, value) }
            if (body != null) setBody(body)
        }.execute { response ->
            val text = readBoundedResponseBody(response.bodyAsChannel(), response.contentLength())
            val didCookie = extractDidCookie(response.headers.getAll("Set-Cookie").orEmpty())
            if (response.status.value !in 200..299) {
                throw IdlixHttpException(response.status.value, text)
            }
            IdlixRawResponse(
                status = response.status.value,
                body = text,
                didCookie = didCookie,
            )
        }

    private suspend fun executeWithRetry(block: suspend () -> IdlixRawResponse): IdlixRawResponse {
        var lastError: Throwable? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            try {
                return block()
            } catch (error: Throwable) {
                if (error is CancellationException) throw error
                lastError = error
                val retryable = when (error) {
                    is IdlixHttpException -> error.status >= 500
                    else -> true
                }
                if (!retryable || attempt == MAX_ATTEMPTS - 1) throw error
                delay(RETRY_DELAY_MS * (attempt + 1))
            }
        }
        throw lastError ?: IdlixException("IDLIX request failed")
    }

    companion object {
        private const val MAX_ATTEMPTS = 3
        private const val RETRY_DELAY_MS = 500L

        private val didCookieRegex = Regex("did=[^;]+", RegexOption.IGNORE_CASE)

        /** Padanan parseCookieHeader pada gist. */
        fun extractDidCookie(setCookieHeaders: List<String>): String {
            for (headerValue in setCookieHeaders) {
                val match = didCookieRegex.find(headerValue)
                if (match != null) return match.value
            }
            return ""
        }

        fun encodePathSegment(value: String): String = value.encodeURLPathPart()

        fun encodeQueryValue(value: String): String = value.encodeURLParameter()

        fun buildQuery(params: Map<String, String>): String =
            params.entries.joinToString("&") { (key, value) ->
                "${encodeQueryValue(key)}=${encodeQueryValue(value)}"
            }
    }
}
