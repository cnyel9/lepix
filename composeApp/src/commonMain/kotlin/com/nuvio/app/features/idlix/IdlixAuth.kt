package com.nuvio.app.features.idlix

import io.ktor.http.HttpMethod
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Login dan logout IDLIX asli, mengikuti spek-login-idlix hasil bedah
 * APK resmi 0.1.58:
 *
 * Login adalah POST auth/login dengan body model LoginRequest resmi
 * (identifier, password, replaceExistingSessions). Server TIDAK
 * mengembalikan token di body; access token dan refresh token datang
 * sebagai cookie sesi (access_token, refresh_token) yang ditangkap
 * IdlixCookieJar dari Set-Cookie respons, persis StoredCookieJar resmi.
 * Body respons hanya dibaca untuk label akun (user.email dan sejenisnya)
 * dan, sebagai pertahanan, dipindai untuk field token bila server suatu
 * saat mengirimnya di body.
 *
 * Kata sandi hanya hidup di parameter fungsi ini selama panggilan login
 * berjalan: tidak ditulis ke log, jejak Diagnostik, atau penyimpanan.
 */
object IdlixAuth {
    private val api = IdlixApi()

    sealed interface LoginOutcome {
        data class Success(val accountLabel: String) : LoginOutcome
        data class Failure(val message: String) : LoginOutcome
    }

    suspend fun login(identifier: String, password: String): LoginOutcome {
        val body = buildJsonObject {
            put("identifier", identifier)
            put("password", password)
            put("replaceExistingSessions", false)
        }.toString()
        val response = try {
            api.request(
                endpoint = "/auth/login",
                method = HttpMethod.Post,
                headers = mapOf("Content-Type" to "application/json"),
                body = body,
            )
        } catch (error: IdlixHttpException) {
            return LoginOutcome.Failure(serverErrorMessage(error.body, error.status))
        } catch (error: Throwable) {
            return LoginOutcome.Failure(error.message ?: "Gagal terhubung ke server IDLIX")
        }

        // Catat nama Set-Cookie respons login ini untuk Diagnostik dan
        // halaman Akun (nama saja): tangkapan terakhir jar saat ini
        // adalah respons login, karena tidak ada request lain di antara.
        IdlixSession.recordLoginSetCookies(
            names = IdlixCookieJar.lastCaptureCookieNames,
            droppedNames = IdlixCookieJar.lastCaptureDroppedNames,
        )
        // Jalur utama resmi: token dari cookie yang baru ditangkap jar.
        IdlixSession.syncTokensFromCookieJar()
        // Jalur pertahanan: token di body JSON, datar atau satu tingkat sarang.
        val parsed = api.parseJsonObject(response.body)
        if (IdlixSession.accessToken == null && parsed != null) {
            val access = findTokenField(parsed, "access_token", "accessToken", "token")
            val refresh = findTokenField(parsed, "refresh_token", "refreshToken")
            if (access != null) {
                IdlixSession.saveSession(accessToken = access, refreshToken = refresh)
            }
        }
        if (IdlixSession.accessToken == null) {
            val fieldMessage = parsed?.let { extractErrorField(it) }
            return LoginOutcome.Failure(fieldMessage ?: "Server tidak menerbitkan sesi login")
        }
        val label = accountLabelFrom(parsed) ?: identifier
        IdlixSession.saveSession(
            accessToken = IdlixSession.accessToken,
            refreshToken = IdlixSession.refreshToken,
            accountLabel = label,
        )
        return LoginOutcome.Success(label)
    }

    /**
     * Keluar: panggil POST auth/logout best-effort (kegagalan diabaikan),
     * lalu hapus token dan cookie sesi lokal apa pun hasil server.
     */
    suspend fun logout() {
        runCatching {
            api.request(
                endpoint = "/auth/logout",
                method = HttpMethod.Post,
                headers = mapOf("Content-Type" to "application/json"),
                body = "{}",
            )
        }
        IdlixSession.clearSession()
    }

    /** Pesan error server apa adanya: field error, lalu message, lalu body mentah. */
    fun serverErrorMessage(body: String, status: Int): String {
        val parsed = runCatching {
            api.parseJsonObject(body)
        }.getOrNull()
        if (parsed != null) {
            extractErrorField(parsed)?.let { return it }
        }
        val trimmed = body.trim()
        return if (trimmed.isNotEmpty()) trimmed.take(300) else "IDLIX HTTP $status"
    }

    private fun extractErrorField(root: JsonObject): String? {
        for (key in listOf("error", "message")) {
            val value = (root[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            if (value != null) return value
        }
        return null
    }

    private fun accountLabelFrom(root: JsonObject?): String? {
        if (root == null) return null
        val user = (root["user"] as? JsonObject) ?: root
        for (key in listOf("email", "username", "displayName", "name")) {
            val value = (user[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            if (value != null) return value
        }
        return null
    }

    private fun findTokenField(root: JsonObject, vararg keys: String): String? {
        for (key in keys) {
            val value = (root[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            if (value != null) return value
        }
        for (child in root.values) {
            val nested = runCatching { child.jsonObject }.getOrNull() ?: continue
            for (key in keys) {
                val value = (nested[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                if (value != null) return value
            }
        }
        return null
    }
}
