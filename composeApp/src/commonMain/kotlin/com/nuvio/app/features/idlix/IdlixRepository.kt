package com.nuvio.app.features.idlix

import io.ktor.util.date.GMTDate
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Port Kotlin dari gist idlix.mjs (ayashiiiyo), satu lawan satu per fungsi.
 * Endpoint, urutan alur, header, dan bentuk hasil mengikuti gist persis.
 * Perbedaan hanya di lapisan transport (IdlixApi): timeout dari factory repo,
 * retry sederhana, dan cek status HTTP. File ini belum disambungkan ke layar
 * mana pun; penyambungan mengikuti wiring-plan.md.
 */
object IdlixRepository {
    private val api = IdlixApi()
    private val json get() = api.json

    private const val MAX_FAILURE_REASON_CHARS = 140

    /**
     * Sebab teknis kegagalan ambil detail terakhir (nama pengecualian dan
     * baris pertama pesannya, biasanya menyebut field yang gagal decode),
     * supaya layar detail bisa menampilkannya ringkas dan kegagalan
     * berikutnya tidak buta. Null bila panggilan detail terakhir berhasil.
     */
    var lastDetailFailureReason: String? = null
        private set

    private fun shortFailureReason(error: Throwable): String {
        val name = error::class.simpleName ?: "Error"
        val message = error.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        val combined = if (message.isEmpty()) name else "$name: $message"
        return combined.take(MAX_FAILURE_REASON_CHARS)
    }

    // ---------- katalog dan jelajahi ----------

    /** GET /homepage, data dikembalikan apa adanya seperti gist. */
    suspend fun getHome(): JsonObject? = api.requestJson("/homepage")

    /** GET /search/trending, data apa adanya seperti gist. */
    suspend fun getTrending(): JsonObject? = api.requestJson("/search/trending")

    /**
     * Kata pencarian populer dari /search/trending. Terbukti dari Diagnostik
     * 0.1.3: payload trending hanya {"trending": [kata, ...],
     * "trendingDetails": [...]} dan BUKAN daftar konten, jadi kata katanya
     * hanya layak jadi saran pencarian, bukan poster Discover.
     */
    suspend fun getTrendingQueries(): List<String> {
        val root = getTrending() ?: return emptyList()
        val words = root["trending"] as? JsonArray ?: return emptyList()
        return words.mapNotNull { element ->
            (element as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
    }

    /** Padanan getPopular(type, page) untuk satu jenis: halaman katalog terurut popularitas. */
    suspend fun getPopular(type: String = "all", page: Int = 1): IdlixPage<IdlixCatalogItem>? =
        when (type) {
            "movie", "movies" -> fetchPage("/movies?sort=popularity&page=$page")
            "series", "tv" -> fetchPage("/series?sort=popularity&page=$page")
            else -> fetchPage("/movies?sort=popularity&page=$page")
        }

    /** Padanan cabang "all" pada getPopular gist: movies dan series diambil paralel. */
    suspend fun getPopularAll(page: Int = 1): IdlixPopularAll = coroutineScope {
        val movies = async { fetchPage("/movies?sort=popularity&page=$page") }
        val series = async { fetchPage("/series?sort=popularity&page=$page") }
        IdlixPopularAll(
            movies = movies.await()?.data.orEmpty(),
            series = series.await()?.data.orEmpty(),
        )
    }

    suspend fun getLatestMovies(page: Int = 1): IdlixPage<IdlixCatalogItem>? =
        fetchPage("/movies?sort=latest&page=$page")

    suspend fun getLatestSeries(page: Int = 1): IdlixPage<IdlixCatalogItem>? =
        fetchPage("/series?sort=latest&page=$page")

    suspend fun getMovies(params: Map<String, String> = emptyMap()): IdlixPage<IdlixCatalogItem>? {
        val query = IdlixApi.buildQuery(params)
        return fetchPage("/movies" + if (query.isNotEmpty()) "?$query" else "")
    }

    suspend fun getSeries(params: Map<String, String> = emptyMap()): IdlixPage<IdlixCatalogItem>? {
        val query = IdlixApi.buildQuery(params)
        return fetchPage("/series" + if (query.isNotEmpty()) "?$query" else "")
    }

    suspend fun getMovieFilterOptions(): JsonObject? = api.requestJson("/movies/filter-options")

    suspend fun getSeriesFilterOptions(): JsonObject? = api.requestJson("/series/filter-options")

    suspend fun getCollections(cursor: String = ""): JsonObject? {
        val suffix = if (cursor.isNotEmpty()) "?cursor=${IdlixApi.encodeQueryValue(cursor)}" else ""
        return api.requestJson("/collections/page$suffix")
    }

    suspend fun getCollectionDetail(slug: String): JsonObject? =
        api.requestJson("/homepage/collection/${IdlixApi.encodePathSegment(slug)}")

    suspend fun getNetworkDetail(slug: String): JsonObject? =
        api.requestJson("/homepage/network/${IdlixApi.encodePathSegment(slug)}")

    /** Gist: data?.data || []. Bentuk elemen belum terverifikasi, jadi JsonElement. */
    suspend fun getCountries(): List<JsonElement> = dataArray("/browse/countries")

    suspend fun getYears(): List<JsonElement> = dataArray("/browse/years")

    // ---------- pencarian dan detail ----------

    /** Gist: data?.results || []. */
    suspend fun search(query: String): List<IdlixSearchItem> {
        val root = api.requestJson("/search?q=${IdlixApi.encodeQueryValue(query)}") ?: return emptyList()
        return runCatching {
            json.decodeFromJsonElement(IdlixSearchResponse.serializer(), root).results
        }.getOrDefault(emptyList())
    }

    suspend fun getMovieDetail(slugOrId: String): IdlixMovieDetail? {
        val root = try {
            api.requestJson("/movies/${IdlixApi.encodePathSegment(slugOrId)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            lastDetailFailureReason = shortFailureReason(e)
            return null
        } ?: return null
        return try {
            json.decodeFromJsonElement(IdlixMovieDetail.serializer(), root)
                .also { lastDetailFailureReason = null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Dulu pengecualian decode dibuang runCatching tanpa jejak;
            // sekarang sebabnya disimpan untuk pesan error layar.
            lastDetailFailureReason = shortFailureReason(e)
            null
        }
    }

    suspend fun getSeriesDetail(slugOrId: String): IdlixSeriesDetail? {
        val root = try {
            api.requestJson("/series/${IdlixApi.encodePathSegment(slugOrId)}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            lastDetailFailureReason = shortFailureReason(e)
            return null
        } ?: return null
        return try {
            json.decodeFromJsonElement(IdlixSeriesDetail.serializer(), root)
                .also { lastDetailFailureReason = null }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            lastDetailFailureReason = shortFailureReason(e)
            null
        }
    }

    suspend fun getSeasonEpisodes(
        seriesSlugOrId: String,
        seasonNumber: Int = 1,
    ): IdlixSeasonEpisodesResponse? {
        val root = api.requestJson(
            "/series/${IdlixApi.encodePathSegment(seriesSlugOrId)}/season/$seasonNumber",
        ) ?: return null
        return runCatching {
            json.decodeFromJsonElement(IdlixSeasonEpisodesResponse.serializer(), root)
        }.getOrNull()
    }

    /** Gist: data?.data || [], prefix movies atau series menurut type. */
    suspend fun getRelated(slugOrId: String, type: String = "movie"): List<IdlixCatalogItem> {
        val prefix = if (type == "series" || type == "tv") "series" else "movies"
        // Related adalah pelengkap layar detail: kegagalan jaringannya (404
        // atau 5xx) tidak boleh menggagalkan pembangunan detail itu sendiri,
        // jadi pengecualian transport ditelan di sini menjadi daftar kosong.
        val root = try {
            api.requestJson("/$prefix/${IdlixApi.encodePathSegment(slugOrId)}/related")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        } ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()
        return data.mapNotNull { element ->
            runCatching {
                json.decodeFromJsonElement(IdlixCatalogItem.serializer(), element)
            }.getOrNull()
        }
    }

    /** Fungsi lokal tanpa jaringan, port persis dari gist. */
    fun parseTargetQuery(query: String): IdlixTargetQuery {
        val sEpMatch = S_EP_REGEX.find(query)
        if (sEpMatch != null) {
            return IdlixTargetQuery(
                title = query.replaceFirst(sEpMatch.value, "").trim(),
                season = sEpMatch.groupValues[1].toIntOrNull(),
                episode = sEpMatch.groupValues[2].toIntOrNull(),
            )
        }
        val epMatch = EP_ONLY_REGEX.find(query)
        if (epMatch != null) {
            return IdlixTargetQuery(
                title = query.replaceFirst(epMatch.value, "").trim(),
                season = 1,
                episode = epMatch.groupValues[1].toIntOrNull(),
            )
        }
        return IdlixTargetQuery(title = query)
    }

    // ---------- stream ----------

    /** Padanan getStream dengan target objek item pada gist. */
    suspend fun getStream(target: IdlixTargetItem): IdlixStream {
        if (target.episodeNumber != null || target.seasonId != null) {
            return resolveStream(
                contentType = "episode",
                contentId = target.id,
                title = target.name ?: target.title ?: "",
            )
        }
        if (target.contentType == "tv_series" || target.contentType == "series") {
            // Path play-info resmi hanya mengenal teks "movie" dan
            // "episode"; tidak ada play-info untuk series utuh. Target
            // series tanpa episode dipecah ke episode pertamanya, sama
            // seperti cabang series pada getStream teks di bawah.
            val detailKey = target.slug ?: target.id
            val seriesDetail = getSeriesDetail(detailKey)
                ?: throw IdlixException("Target not found for series: $detailKey")
            val episodes = getSeasonEpisodes(seriesDetail.detailKey, 1)?.episodeList.orEmpty()
            val episodeItem = episodes.firstOrNull()
                ?: throw IdlixException("No episodes found for series: $detailKey")
            val episodeNumber = episodeItem.episodeNumber ?: 1
            val title = "${seriesDetail.title} S01" +
                "E${episodeNumber.toString().padStart(2, '0')} - ${episodeItem.name}"
            return resolveStream(
                contentType = "episode",
                contentId = episodeItem.id,
                title = title,
            )
        }
        return resolveStream(
            contentType = "movie",
            contentId = target.id,
            title = target.title ?: "",
        )
    }

    /** Padanan getStream dengan target string pada gist (UUID atau teks judul). */
    suspend fun getStream(
        target: String,
        season: Int? = null,
        episode: Int? = null,
    ): IdlixStream {
        if (UUID_REGEX.matches(target)) {
            return resolveStream(contentType = "movie", contentId = target, title = "")
        }
        val parsed = parseTargetQuery(target)
        val seasonNumber = season ?: parsed.season
        val episodeNumber = episode ?: parsed.episode
        val results = search(parsed.title.ifBlank { target })
        val first = results.firstOrNull()
            ?: throw IdlixException("Target not found for query: $target")

        if (first.isSeries) {
            val seriesDetail = getSeriesDetail(first.detailKey)
                ?: throw IdlixException("Target not found for query: $target")
            val sNum = seasonNumber ?: 1
            val eNum = episodeNumber ?: 1
            val seasonData = getSeasonEpisodes(seriesDetail.detailKey, sNum)
            val episodes = seasonData?.episodeList.orEmpty()
            val episodeItem = episodes.firstOrNull { it.episodeNumber == eNum } ?: episodes.firstOrNull()
                ?: throw IdlixException("Episode $eNum not found for season $sNum")
            val title = "${seriesDetail.title} S${sNum.toString().padStart(2, '0')}" +
                "E${eNum.toString().padStart(2, '0')} - ${episodeItem.name}"
            return resolveStream(contentType = "episode", contentId = episodeItem.id, title = title)
        }
        return resolveStream(
            contentType = "movie",
            contentId = first.id,
            title = first.title ?: "",
        )
    }

    /** Padanan getStream dengan contentType dan contentId eksplisit pada gist (options). */
    suspend fun getStream(
        contentType: String,
        contentId: String,
        title: String = "",
    ): IdlixStream = resolveStream(contentType, contentId, title)

    /**
     * Contoh request detail untuk Diagnostik: satu GET detail film contoh
     * yang mencatat nama cookie yang benar benar terkirim pada request itu
     * (dari header Cookie gabungan jar yang dipakai IdlixApi) dan hasilnya.
     * Kegagalan HTTP mencetak status dan potongan isi respons, sama seperti
     * tahap lain pada jejak, supaya penolakan detail terbaca sebabnya.
     */
    suspend fun traceDetailSample(slug: String): List<String> {
        val steps = mutableListOf<String>()
        val endpoint = "/movies/${IdlixApi.encodePathSegment(slug)}"
        val sentCookieNames = IdlixCookieJar.cookieNames()
        steps += "detail contoh -> GET $endpoint"
        steps += "detail contoh -> Cookie terkirim: " +
            if (sentCookieNames.isEmpty()) "tidak ada" else sentCookieNames.joinToString(", ")
        try {
            val res = api.request(endpoint)
            steps += "detail contoh -> HTTP ${res.status}"
        } catch (e: CancellationException) {
            throw e
        } catch (e: IdlixHttpException) {
            steps += "detail contoh -> HTTP ${e.status}: ${idlixTraceSnippet(e.body)}"
        } catch (e: Throwable) {
            val message = e.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
            steps += "detail contoh -> gagal: ${if (message.isEmpty()) (e::class.simpleName ?: "Error") else message.take(200)}"
        }
        return steps
    }

    /**
     * Jejak tahap resolveStream untuk Diagnostik: menjalankan alur stream
     * penuh sambil mengumpulkan baris tahap dari onStep. Pengecualian tidak
     * dilempar ulang; baris terakhir menjadi "GAGAL: <pesan ringkas>".
     *
     * Jejak membuka dengan identitas sesi (status sesi Tamu atau Masuk,
     * status X-Idlix-Device, jumlah dan nama cookie dalam jar) sebagai
     * pengganti tahap bootstrap yang dicabut: klien resmi tidak punya
     * bootstrap sebelum putar, jadi tidak ada tahap sesi lain yang perlu
     * ditiru.
     */
    suspend fun traceStream(
        contentType: String,
        contentId: String,
        title: String = "",
    ): List<String> {
        val steps = mutableListOf<String>()
        try {
            resolveStream(
                contentType = contentType,
                contentId = contentId,
                title = title,
                onStep = { step -> steps += step },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IdlixHttpException) {
            steps += "GAGAL: IDLIX HTTP ${e.status}: ${idlixTraceSnippet(e.body)}"
        } catch (e: Throwable) {
            val message = e.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
            val summary = if (message.isEmpty()) (e::class.simpleName ?: "Error") else message
            steps += "GAGAL: ${summary.take(200)}"
        }
        return steps
    }

    /**
     * Inti alur stream mengikuti model resmi IDLIX 0.1.58: play-info
     * berdiskriminator kind (gate, pending, pentos), claim atau refresh-claim
     * bila perlu, redeem tanpa Origin dan Referer, lalu kualitas HLS dibaca
     * best effort dari manifest master. Payload gaya lama tanpa kind tetap
     * ditoleransi: gateToken diperlakukan sebagai gate, claim sebagai pentos.
     */
    private suspend fun resolveStream(
        contentType: String,
        contentId: String,
        title: String,
        onStep: (String) -> Unit = {},
    ): IdlixStream {
        // Segmen contentType path play-info resmi hanya teks "movie" atau
        // "episode"; nilai lain ditolak di sini supaya tidak ada jalur
        // yang mengirim segmen di luar pola resmi.
        val playInfoType = when (contentType) {
            "movie", "episode" -> contentType
            else -> throw IdlixException("Unsupported play-info contentType: $contentType")
        }
        // Tanpa bootstrap: meniru klien resmi, konteks sesi (cookie jar
        // sejak aplikasi start, X-Idlix-Device, User-Agent) sudah terpasang
        // oleh IdlixApi pada setiap request, jadi play-info bisa langsung
        // dipanggil. Identitas sesi dicetak untuk Diagnostik.
        IdlixSession.identityLines().forEach(onStep)

        // Bungkus play-info supaya kegagalan HTTP-nya tercatat sebagai
        // tahap Diagnostik (status dan potongan isi) sebelum dilempar ulang;
        // perilaku putar tidak berubah.
        suspend fun fetchPlayInfo(): IdlixRawResponse =
            try {
                api.request("/watch/play-info/$playInfoType/$contentId")
            } catch (e: IdlixHttpException) {
                onStep("play-info $playInfoType/$contentId -> HTTP ${e.status}: ${idlixTraceSnippet(e.body)}")
                throw e
            }

        var playInfoRes = fetchPlayInfo()
        var playInfo = api.parseJsonObject(playInfoRes.body)
        var didCookie = playInfoRes.didCookie

        // kind pending: tunggu lalu minta play-info lagi, maksimal 3 kali
        // pengulangan; sesudah itu menyerah dengan IdlixException.
        var pendingRepeats = 0
        while (playInfo?.string("kind") == "pending") {
            onStep("play-info $playInfoType/$contentId -> HTTP ${playInfoRes.status}, kind pending")
            if (pendingRepeats >= 3) {
                throw IdlixException("Play info still pending for $playInfoType/$contentId")
            }
            pendingRepeats++
            val pending = playInfo ?: break
            val waitMs = pending.long("remainingMs")
                ?: maxOf(
                    0L,
                    (pending.long("unlockAt") ?: 0L) - (pending.long("serverNow") ?: GMTDate().timestamp),
                )
            val safeWaitMs = maxOf(0L, waitMs)
            onStep("pending -> tunggu ${safeWaitMs}ms, ulangi play-info ($pendingRepeats/3)")
            if (safeWaitMs > 0) delay(safeWaitMs)
            playInfoRes = fetchPlayInfo()
            playInfo = api.parseJsonObject(playInfoRes.body)
            if (playInfoRes.didCookie.isNotEmpty()) didCookie = playInfoRes.didCookie
        }

        if (playInfo == null) {
            throw IdlixException("Failed to obtain play info for $playInfoType/$contentId")
        }
        val kind = playInfo.string("kind")
        onStep("play-info $playInfoType/$contentId -> HTTP ${playInfoRes.status}, kind ${kind ?: "tanpa kind"}")
        if (playInfo.string("gateToken") == null && playInfo.string("claim") == null) {
            throw IdlixException("Failed to obtain play info for $playInfoType/$contentId")
        }

        var claimData: JsonObject
        val isGate = kind == "gate" || (kind != "pentos" && playInfo.string("gateToken") != null)
        if (isGate) {
            // Masa gate resmi dijalani lokal murni: hitung mundur dari
            // unlockAt dikurangi serverNow pada respons play-info yang
            // sama, tanpa konstanta tidur lepas warisan gist dan tanpa
            // buffer tambahan, lalu claim dikirim tepat saat gerbang
            // terbuka.
            val unlockAt = playInfo.long("unlockAt") ?: 0L
            val serverNow = playInfo.long("serverNow") ?: GMTDate().timestamp
            val waitMs = maxOf(0L, unlockAt - serverNow)
            onStep("gate -> tunggu ${waitMs}ms sebelum claim (unlockAt - serverNow)")
            if (waitMs > 0) delay(waitMs)

            val claimBody = buildJsonObject {
                put("gateToken", playInfo.string("gateToken") ?: "")
            }.toString()
            val claimHeaders = mutableMapOf("Content-Type" to "application/json")
            if (didCookie.isNotEmpty()) claimHeaders["Cookie"] = didCookie
            // Ringkasan request claim untuk Diagnostik: nama header dan
            // nama cookie saja, nilai token dan cookie tidak pernah dicetak.
            val claimCookieNames = (
                IdlixCookieJar.cookieNames() +
                    if (didCookie.isNotEmpty()) listOf("did") else emptyList()
                ).distinct()
            onStep("claim -> request POST /watch/session/claim")
            onStep(
                "claim -> header: User-Agent terpasang, " +
                    "X-Idlix-Device ${if (IdlixApi.deviceIdHeader() != null) "terpasang" else "tidak terpasang"}, " +
                    "tanpa Authorization (sesi murni cookie), " +
                    "Cookie terkirim: ${if (claimCookieNames.isEmpty()) "tidak ada" else claimCookieNames.joinToString(", ")}",
            )
            onStep(
                "claim -> body field: " +
                    (api.parseJsonObject(claimBody)?.keys?.joinToString(", ") ?: "-"),
            )
            val claimRes = try {
                api.request(
                    endpoint = "/watch/session/claim",
                    method = HttpMethod.Post,
                    headers = claimHeaders,
                    body = claimBody,
                )
            } catch (e: IdlixHttpException) {
                onStep("claim -> HTTP ${e.status}: ${idlixTraceSnippet(e.body)}")
                throw e
            }
            onStep("claim -> HTTP ${claimRes.status}: ${idlixTraceSnippet(claimRes.body)}")
            val parsedClaim = api.parseJsonObject(claimRes.body)
            if (parsedClaim == null || parsedClaim.string("claim") == null) {
                throw IdlixException("Playback gate claim failed: ${claimRes.body}")
            }
            claimData = parsedClaim
            onStep("claim -> ok (claimExpiresAt ${claimData.string("claimExpiresAt") ?: "-"})")
        } else {
            // kind pentos, atau payload lama yang langsung membawa claim:
            // data klaim adalah playInfo itu sendiri.
            claimData = playInfo
            onStep("pentos -> klaim langsung dari play-info")
        }

        // Refresh-claim: klaim yang hampir kedaluwarsa (60 detik atau kurang)
        // diperbarui lebih dulu bila server memberi renewalToken.
        val renewalToken = claimData.string("renewalToken")
        val claimExpiresAt = claimData.long("claimExpiresAt")
        if (renewalToken != null && claimExpiresAt != null &&
            claimExpiresAt - GMTDate().timestamp <= 60_000L
        ) {
            val refreshBody = buildJsonObject {
                put("renewalToken", renewalToken)
            }.toString()
            val refreshHeaders = mutableMapOf("Content-Type" to "application/json")
            if (didCookie.isNotEmpty()) refreshHeaders["Cookie"] = didCookie
            val refreshed = try {
                val refreshRes = api.request(
                    endpoint = "/watch/session/refresh-claim",
                    method = HttpMethod.Post,
                    headers = refreshHeaders,
                    body = refreshBody,
                )
                onStep("refresh-claim -> HTTP ${refreshRes.status}: ${idlixTraceSnippet(refreshRes.body)}")
                api.parseJsonObject(refreshRes.body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IdlixHttpException) {
                onStep("refresh-claim -> HTTP ${e.status}: ${idlixTraceSnippet(e.body)}")
                null
            } catch (e: Throwable) {
                null
            }
            if (refreshed != null && refreshed.string("claim") != null) {
                val merged = buildJsonObject {
                    claimData.forEach { (key, value) -> put(key, value) }
                    listOf("claim", "claimExpiresAt", "renewalToken", "redeemUrl").forEach { key ->
                        refreshed[key]?.let { value -> put(key, value) }
                    }
                }
                claimData = merged
                onStep("refresh-claim -> ok")
            } else {
                onStep("refresh-claim -> gagal, pakai klaim lama")
            }
        }

        val redeemUrl = claimData.string("redeemUrl")?.takeIf { it.isNotBlank() }
            ?: "/watch/session/redeem"
        val redeemBody = buildJsonObject {
            put("claim", claimData.string("claim") ?: "")
        }.toString()
        val redeemHeaders = mutableMapOf(
            "Content-Type" to "application/json",
            "Cache-Control" to "no-store",
        )
        if (didCookie.isNotEmpty()) redeemHeaders["Cookie"] = didCookie
        onStep("redeem -> request POST $redeemUrl")
        val streamInfoRes = try {
            api.request(
                endpoint = redeemUrl,
                method = HttpMethod.Post,
                headers = redeemHeaders,
                body = redeemBody,
            )
        } catch (e: IdlixHttpException) {
            onStep("redeem -> HTTP ${e.status}: ${idlixTraceSnippet(e.body)}")
            throw e
        }
        onStep("redeem -> HTTP ${streamInfoRes.status}: ${idlixTraceSnippet(streamInfoRes.body)}")
        val streamInfo = api.parseJsonObject(streamInfoRes.body)
            ?: throw IdlixException("Failed to redeem stream: ${streamInfoRes.body}")
        val redeemCode = streamInfo.string("code")
        if (redeemCode != null && redeemCode != "ok") {
            throw IdlixException("Failed to redeem stream: ${streamInfoRes.body}")
        }

        val masterUrl = streamInfo.string("url")
            ?: throw IdlixException("Failed to redeem stream: missing url")
        val subtitles = (streamInfo["subtitles"] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            IdlixSubtitle(
                lang = obj.string("lang"),
                label = obj.string("label"),
                url = obj.string("path"),
            )
        }
        val masterHost = masterUrl.substringAfter("://", masterUrl).substringBefore("/").substringBefore(":")
        if (masterHost == "majorplay.net" || masterHost.endsWith(".majorplay.net")) {
            onStep("redeem -> url host majorplay.net, subtitle ${subtitles.size}")
        } else {
            onStep("redeem -> url di luar pola majorplay (host $masterHost), tetap dipakai")
        }

        // Kualitas HLS sekarang best effort tanpa Origin dan Referer: gagal
        // fetch tidak menggagalkan stream, pemain membaca rendisi dari
        // playlist master sendiri.
        val qualities = runCatching {
            val manifestRes = api.request(endpoint = masterUrl)
            parseHlsQualities(manifestRes.body, masterUrl)
        }.getOrDefault(emptyList())
        onStep("manifest -> kualitas ${qualities.size}")

        val resolvedVideoId = streamInfo.string("videoId") ?: claimData.string("videoId")
        return IdlixStream(
            title = title.ifBlank { claimData.string("title") ?: resolvedVideoId ?: "" },
            videoId = resolvedVideoId,
            masterManifest = masterUrl,
            qualities = qualities,
            subtitles = subtitles,
            expiresAt = streamInfo.string("expiresAt"),
            ttlSeconds = streamInfo.long("ttlSeconds"),
        )
    }

    // ---------- download ----------

    /**
     * Padanan download() gist pada mode streamOnly: menjalankan getStream lalu
     * memilih kualitas (bawaan 720p, cadangan kualitas terakhir, terakhir
     * master). Penulisan berkas MP4 (di gist memakai ffmpeg) menyusul pada
     * tahap unduhan; fungsi ini mengembalikan data stream terpilih.
     */
    suspend fun download(target: IdlixTargetItem, preferredQuality: String = "720p"): IdlixDownloadSelection =
        selectionFrom(getStream(target), preferredQuality)

    suspend fun download(
        target: String,
        preferredQuality: String = "720p",
        season: Int? = null,
        episode: Int? = null,
    ): IdlixDownloadSelection =
        selectionFrom(getStream(target, season, episode), preferredQuality)

    private fun selectionFrom(stream: IdlixStream, preferredQuality: String): IdlixDownloadSelection {
        val selected = stream.qualities.firstOrNull {
            it.quality.equals(preferredQuality, ignoreCase = true)
        } ?: stream.qualities.lastOrNull()
        val sanitizedTitle = (stream.title.ifBlank { "video" }).replace(UNSAFE_FILENAME_REGEX, "_")
        return IdlixDownloadSelection(
            title = stream.title,
            filename = "$sanitizedTitle.mp4",
            qualities = stream.qualities,
            subtitles = stream.subtitles,
            selectedUrl = selected?.url ?: stream.masterManifest,
        )
    }

    // ---------- pembantu ----------

    private suspend fun fetchPage(endpoint: String): IdlixPage<IdlixCatalogItem>? {
        val root = api.requestJson(endpoint) ?: return null
        return runCatching {
            json.decodeFromJsonElement(IdlixPage.serializer(IdlixCatalogItem.serializer()), root)
        }.getOrNull()
    }

    private suspend fun dataArray(endpoint: String): List<JsonElement> {
        val root = api.requestJson(endpoint) ?: return emptyList()
        return (root["data"] as? JsonArray)?.toList() ?: emptyList()
    }

    /** Port penguraian #EXT-X-STREAM-INF pada gist: NAME dan BANDWIDTH saja. */
    private fun parseHlsQualities(manifestText: String, masterUrl: String): List<IdlixQuality> {
        val qualities = mutableListOf<IdlixQuality>()
        val lines = manifestText.split(LINE_SPLIT_REGEX)
        for (i in lines.indices) {
            val line = lines[i]
            if (!line.startsWith("#EXT-X-STREAM-INF:")) continue
            val name = NAME_REGEX.find(line)?.groupValues?.get(1) ?: "default"
            val bandwidth = BANDWIDTH_REGEX.find(line)?.groupValues?.get(1)?.toLongOrNull()
            val streamUrl = lines.getOrNull(i + 1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            qualities += IdlixQuality(
                quality = name,
                bandwidth = bandwidth,
                url = resolveAgainstBase(streamUrl, masterUrl),
            )
        }
        return qualities
    }

    /** Padanan new URL(relative, base).href untuk kasus HLS umum. */
    private fun resolveAgainstBase(url: String, base: String): String {
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        val schemeSep = base.indexOf("://")
        if (schemeSep < 0) return url
        val scheme = base.substring(0, schemeSep)
        if (url.startsWith("//")) return "$scheme:$url"
        val hostEnd = base.indexOf('/', schemeSep + 3)
        val origin = if (hostEnd < 0) base else base.substring(0, hostEnd)
        if (url.startsWith("/")) return origin + url
        val directory = base.substringBefore('?').let {
            if (it.endsWith("/")) it else it.substringBeforeLast('/') + "/"
        }
        return directory + url
    }

    private fun JsonObject.string(name: String): String? =
        (this[name] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull

    private fun JsonObject.long(name: String): Long? {
        val primitive = this[name] as? kotlinx.serialization.json.JsonPrimitive ?: return null
        return primitive.longOrNull ?: primitive.contentOrNull?.toLongOrNull()
    }

    private val S_EP_REGEX = Regex("""(?:s|season\s*)(\d+)\s*(?:e|ep|eps|episode\s*)(\d+)""", RegexOption.IGNORE_CASE)
    private val EP_ONLY_REGEX = Regex("""(?:ep|eps|episode)\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val UUID_REGEX = Regex(
        """^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$""",
        RegexOption.IGNORE_CASE,
    )
    private val NAME_REGEX = Regex("NAME=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val BANDWIDTH_REGEX = Regex("""BANDWIDTH=(\d+)""", RegexOption.IGNORE_CASE)
    private val LINE_SPLIT_REGEX = Regex("""\r?\n""")
    private val UNSAFE_FILENAME_REGEX = Regex("""[/\\?%*:|"<>]""")
}
