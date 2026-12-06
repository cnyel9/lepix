package com.nuvio.app.features.idlix

/**
 * Peta samping identitas IDLIX untuk LePix.
 *
 * Lapisan UI app bekerja dengan kunci meta berupa detailKey IDLIX (slug bila
 * ada, selain itu id), sedangkan play-info IDLIX membutuhkan id konten dan id
 * episode asli. Peta ini menjembatani keduanya: diisi saat item katalog,
 * hasil pencarian, dan detail dipetakan, lalu dibaca resolver stream.
 *
 * Keputusan id episode (Tahap B): MetaVideo.id diisi id episode ASLI dari API,
 * bukan id gabungan "{metaId}:{season}:{episode}". Bukti dari kode player:
 * NextEpisodeInfo.videoId diambil verbatim dari MetaVideo.id
 * (PlayerScreenRuntimeEffects) lalu diteruskan ke
 * PlayerStreamsRepository.loadEpisodeStreams, jadi id di MetaVideo memang
 * yang mengalir ke pencarian stream episode berikutnya. Id gabungan tetap
 * muncul sebagai playbackVideoId yang dibangun buildPlaybackVideoId dari
 * parentMetaId + season + episode di layar detail, dan resolver stream
 * memecahnya kembali memakai season/episode pada target pencarian plus peta
 * di sini.
 */
object IdlixPlaybackRegistry {
    private val contentIdByMetaKey = mutableMapOf<String, String>()
    private val contentTypeByMetaKey = mutableMapOf<String, String>()
    private val episodeIdByKey = mutableMapOf<String, String>()
    private val episodeKeyById = mutableMapOf<String, Triple<String, Int, Int>>()

    /** Pasangan season/episode hasil parseTargetQuery terakhir di pencarian, untuk preseleksi. */
    var pendingTargetSeason: Int? = null
    var pendingTargetEpisode: Int? = null

    fun registerContent(metaKey: String, contentId: String, contentType: String? = null) {
        if (metaKey.isBlank() || contentId.isBlank()) return
        contentIdByMetaKey[metaKey] = contentId
        contentIdByMetaKey[contentId] = contentId
        val normalizedType = when (contentType?.trim()?.lowercase()) {
            "movie" -> "movie"
            "series", "tv", "tv_series" -> "series"
            else -> null
        }
        if (normalizedType != null) {
            contentTypeByMetaKey[metaKey] = normalizedType
            contentTypeByMetaKey[contentId] = normalizedType
        }
    }

    fun contentIdFor(metaKey: String): String? = contentIdByMetaKey[metaKey]

    /** True bila kunci ini pernah dipetakan dari data IDLIX oleh permukaan mana pun. */
    fun isKnownContent(metaKey: String): Boolean = contentIdByMetaKey.containsKey(metaKey)

    /** Tipe ("movie"/"series") yang tercatat saat kunci ini dipetakan, bila ada. */
    fun contentTypeFor(metaKey: String): String? = contentTypeByMetaKey[metaKey]

    fun registerEpisode(seriesKey: String, season: Int, episode: Int, episodeId: String) {
        if (seriesKey.isBlank() || episodeId.isBlank()) return
        episodeIdByKey["$seriesKey|$season|$episode"] = episodeId
        episodeKeyById[episodeId] = Triple(seriesKey, season, episode)
    }

    fun episodeIdFor(seriesKey: String, season: Int, episode: Int): String? =
        episodeIdByKey["$seriesKey|$season|$episode"]

    fun episodeKeyForId(episodeId: String): Triple<String, Int, Int>? = episodeKeyById[episodeId]

    fun isKnownEpisodeId(id: String): Boolean = episodeKeyById.containsKey(id)
}
