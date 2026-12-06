package com.nuvio.app.features.idlix

import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamProxyHeaders
import com.nuvio.app.features.streams.StreamSubtitle

const val IDLIX_STREAM_ADDON_ID = "idlix"
const val IDLIX_STREAM_ADDON_NAME = "IDLIX"

/**
 * Menyelesaikan stream IDLIX untuk satu target pencarian stream app (type dan
 * videoId ala Stremio, plus season/episode) menjadi daftar [StreamItem] yang
 * tampil sebagai grup addon "IDLIX".
 *
 * Untuk series, videoId bisa berupa id episode asli dari API (MetaVideo.id),
 * id gabungan "{metaId}:{season}:{episode}" dari buildPlaybackVideoId, atau
 * kunci meta series itu sendiri. [IdlixPlaybackRegistry] menjembatani ketiganya
 * ke id episode asli yang dibutuhkan play-info; bila peta belum terisi, detail
 * series dan episode season diambil dari jaringan lalu didaftarkan.
 */
suspend fun resolveIdlixStreamItems(
    type: String,
    videoId: String,
    season: Int?,
    episode: Int?,
): List<StreamItem> {
    val stream = when (type) {
        "movie" -> {
            val contentId = IdlixPlaybackRegistry.contentIdFor(videoId)
                ?: IdlixRepository.getMovieDetail(videoId)?.id
                ?: videoId
            IdlixRepository.getStream("movie", contentId, "")
        }

        "series" -> {
            val episodeId = resolveIdlixEpisodeId(videoId, season, episode) ?: return emptyList()
            IdlixRepository.getStream("episode", episodeId, "")
        }

        else -> return emptyList()
    }
    return stream.toStreamItems()
}

private suspend fun resolveIdlixEpisodeId(
    videoId: String,
    season: Int?,
    episode: Int?,
): String? {
    if (IdlixPlaybackRegistry.isKnownEpisodeId(videoId)) return videoId

    val parentKey = videoId.substringBefore(":")
    val parts = videoId.split(":")
    val seasonNumber = season ?: parts.getOrNull(1)?.toIntOrNull()
    val episodeNumber = episode ?: parts.getOrNull(2)?.toIntOrNull()

    if (seasonNumber != null && episodeNumber != null) {
        IdlixPlaybackRegistry.episodeIdFor(parentKey, seasonNumber, episodeNumber)
            ?.let { return it }
    }

    val detail = IdlixRepository.getSeriesDetail(parentKey) ?: return null
    val resolvedSeason = seasonNumber ?: 1
    val episodes = IdlixRepository.getSeasonEpisodes(detail.detailKey, resolvedSeason)
        ?.episodeList
        .orEmpty()
    if (episodes.isEmpty()) return null

    episodes.forEach { item ->
        val number = item.episodeNumber ?: return@forEach
        IdlixPlaybackRegistry.registerEpisode(parentKey, resolvedSeason, number, item.id)
        if (detail.detailKey != parentKey) {
            IdlixPlaybackRegistry.registerEpisode(detail.detailKey, resolvedSeason, number, item.id)
        }
    }

    val selected = episodes.firstOrNull { it.episodeNumber == episodeNumber } ?: episodes.first()
    return selected.id
}

private fun IdlixStream.toStreamItems(): List<StreamItem> {
    val subtitles = subtitles.mapNotNull { subtitle ->
        subtitle.url?.let { url ->
            StreamSubtitle(
                url = url,
                language = subtitle.lang ?: "unknown",
                name = subtitle.label,
            )
        }
    }
    val hints = StreamBehaviorHints(
        bingeGroup = IDLIX_STREAM_ADDON_ID,
        notWebReady = true,
        proxyHeaders = StreamProxyHeaders(
            request = mapOf(
                "Origin" to IdlixConfig.origin,
                "Referer" to "${IdlixConfig.origin}/",
                "User-Agent" to IdlixUserAgent.build(),
            ),
        ),
    )

    fun item(name: String?, url: String, description: String?): StreamItem = StreamItem(
        name = name,
        title = title,
        description = description,
        url = url,
        addonName = IDLIX_STREAM_ADDON_NAME,
        addonId = IDLIX_STREAM_ADDON_ID,
        streamType = "hls",
        behaviorHints = hints,
        externalSubtitles = subtitles,
    )

    // Kualitas tertinggi dulu; bandwidth yang tidak diketahui selalu paling akhir.
    val sortedQualities = qualities.sortedWith(
        compareByDescending<IdlixQuality> { it.bandwidth ?: Long.MIN_VALUE },
    )
    return buildList {
        add(item(name = "Auto", url = masterManifest, description = null))
        sortedQualities.forEach { quality ->
            add(
                item(
                    name = quality.quality,
                    url = quality.url,
                    description = quality.bandwidth?.let { "Bandwidth ${formatBandwidthMbps(it)} Mbps" },
                ),
            )
        }
    }
}

/** Bandwidth bps menjadi Mbps dengan satu angka desimal, tanpa API khusus platform. */
private fun formatBandwidthMbps(bandwidth: Long): String {
    val tenths = bandwidth / 100_000
    return "${tenths / 10}.${tenths % 10}"
}
