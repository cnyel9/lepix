package com.nuvio.app.features.idlix

import co.touchlab.kermit.Logger
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.MetaVideo
import kotlinx.coroutines.CancellationException

/**
 * Pembangun MetaDetails dari API IDLIX untuk layar detail.
 *
 * Id MetaDetails selalu kunci yang diminta pemanggil (detailKey: slug bila
 * ada, selain itu id konten), supaya cocok dengan id MetaPreview yang
 * menavigasi ke layar ini. Id konten asli dan id episode asli didaftarkan ke
 * IdlixPlaybackRegistry karena play-info IDLIX membutuhkannya.
 *
 * Keputusan id episode: MetaVideo.id adalah id episode ASLI dari API
 * (IdlixEpisode.id), bukan id gabungan. Lihat IdlixPlaybackRegistry.
 */
object IdlixMetaBuilder {
    private val log = Logger.withTag("IdlixMetaBuilder")

    /**
     * Sebab teknis kegagalan build terakhir, diteruskan MetaDetailsRepository
     * ke teks error layar supaya kegagalan tidak tampil generik buta.
     * Diisi dari IdlixRepository.lastDetailFailureReason (penyebab terbanyak:
     * decode detail) atau dari pengecualian build itu sendiri.
     */
    var lastFailureReason: String? = null
        private set

    suspend fun buildMeta(type: String, key: String): MetaDetails? {
        if (key.isBlank()) return null
        val normalizedType = type.trim().lowercase()
        val primary = tryBuild(normalizedType, key)
        if (primary != null) {
            lastFailureReason = null
            return primary
        }
        // Tipe yang tercatat di registry saat item ini dipetakan adalah bukti
        // dari data IDLIX sendiri; bila tipe dari rute berbeda, coba tipe itu.
        val knownType = IdlixPlaybackRegistry.contentTypeFor(key)
        if (knownType != null && knownType != normalizedType) {
            log.w { "Retrying meta build with registry type=$knownType for key=$key (route type=$normalizedType)" }
            val retried = tryBuild(knownType, key)
            if (retried != null) {
                lastFailureReason = null
                return retried
            }
        }
        if (lastFailureReason == null) {
            lastFailureReason = IdlixRepository.lastDetailFailureReason
        }
        return null
    }

    private suspend fun tryBuild(type: String, key: String): MetaDetails? =
        try {
            when (type) {
                "movie" -> buildMovieMeta(key)
                "series" -> buildSeriesMeta(key)
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Kegagalan tidak lagi ditelan diam diam: dicatat dengan sebabnya.
            // Pemanggil (MetaDetailsRepository) memutuskan tampilannya: untuk
            // id yang dikenal sebagai konten IDLIX, kegagalan ini tampil
            // sebagai error IDLIX, bukan jatuh ke parser addon.
            log.e(e) { "IDLIX meta build failed type=$type key=$key" }
            val name = e::class.simpleName ?: "Error"
            val message = e.message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
            lastFailureReason = (if (message.isEmpty()) name else "$name: $message").take(140)
            null
        }

    /**
     * Gist menerima slugOrId dan klien acuan menavigasi dengan slug, jadi
     * kunci rute dicoba lebih dulu. Bila hasilnya kosong dan registry
     * menyimpan id konten yang berbeda (misalnya kunci adalah slug sedangkan
     * endpoint hanya menjawab id), id konten dicoba sebagai cadangan.
     */
    private suspend fun fetchMovieDetail(key: String): IdlixMovieDetail? {
        IdlixRepository.getMovieDetail(key)?.let { return it }
        val contentId = IdlixPlaybackRegistry.contentIdFor(key)
        if (contentId != null && contentId != key) {
            log.w { "Movie detail empty for key=$key, retrying with content id=$contentId" }
            return IdlixRepository.getMovieDetail(contentId)
        }
        return null
    }

    private suspend fun fetchSeriesDetail(key: String): IdlixSeriesDetail? {
        IdlixRepository.getSeriesDetail(key)?.let { return it }
        val contentId = IdlixPlaybackRegistry.contentIdFor(key)
        if (contentId != null && contentId != key) {
            log.w { "Series detail empty for key=$key, retrying with content id=$contentId" }
            return IdlixRepository.getSeriesDetail(contentId)
        }
        return null
    }

    private suspend fun buildMovieMeta(key: String): MetaDetails? {
        val detail = fetchMovieDetail(key) ?: return null
        val title = detail.title?.takeIf { it.isNotBlank() } ?: return null

        IdlixPlaybackRegistry.registerContent(key, detail.id, "movie")
        IdlixPlaybackRegistry.registerContent(detail.slug ?: detail.id, detail.id, "movie")

        return MetaDetails(
            id = key,
            type = "movie",
            name = title,
            poster = detail.posterUrl,
            background = detail.backdropUrl ?: detail.posterUrl,
            description = detail.overview,
            releaseInfo = detail.releaseDate?.takeIf { it.length >= 4 }?.substring(0, 4),
            imdbRating = detail.voteAverage,
            runtime = detail.runtimeMinutes?.let { "$it min" },
            genres = detail.genres.mapNotNull { it.name?.takeIf { name -> name.isNotBlank() } },
            cast = detail.cast.toMetaPersons(),
            videos = emptyList(),
            moreLikeThis = IdlixRepository.getRelated(key, "movie")
                .mapNotNull { it.toMetaPreview() },
            moreLikeThisSource = null,
        )
    }

    private suspend fun buildSeriesMeta(key: String): MetaDetails? {
        val detail = fetchSeriesDetail(key) ?: return null
        val title = detail.title?.takeIf { it.isNotBlank() } ?: return null

        IdlixPlaybackRegistry.registerContent(key, detail.id, "series")
        IdlixPlaybackRegistry.registerContent(detail.detailKey, detail.id, "series")

        val seasonNumbers = detail.seasons
            .mapNotNull { it.seasonNumber }
            .distinct()
            .sorted()
            .takeIf { it.isNotEmpty() }
            ?: detail.defaultSeason?.seasonNumber?.let { listOf(it) }
            ?: (1..(detail.numberOfSeasons?.takeIf { it > 0 } ?: 1)).toList()

        val seriesKeys = listOf(key, detail.detailKey, detail.id).distinct()
        val videos = mutableListOf<MetaVideo>()
        for (season in seasonNumbers) {
            // Satu season yang gagal diambil (endpoint season menjawab error)
            // tidak boleh menggagalkan seluruh detail series; season itu
            // dilewati, detail tetap tampil dengan season yang berhasil.
            val response = try {
                IdlixRepository.getSeasonEpisodes(detail.detailKey, season)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                log.e(e) { "IDLIX season episodes failed key=$key season=$season" }
                null
            } ?: continue
            response.episodeList.forEachIndexed { index, episode ->
                val episodeNumber = episode.episodeNumber
                videos += MetaVideo(
                    id = episode.id,
                    title = episode.name?.takeIf { it.isNotBlank() }
                        ?: "Episode ${episodeNumber ?: index + 1}",
                    released = episode.airDate,
                    available = episode.hasVideo ?: true,
                    thumbnail = episode.stillUrl,
                    season = season,
                    episode = episodeNumber,
                    overview = episode.overview,
                    runtime = episode.runtime,
                    rating = episode.voteAverage?.toDoubleOrNull(),
                )
                if (episodeNumber != null) {
                    seriesKeys.forEach { seriesKey ->
                        IdlixPlaybackRegistry.registerEpisode(
                            seriesKey = seriesKey,
                            season = season,
                            episode = episodeNumber,
                            episodeId = episode.id,
                        )
                    }
                }
            }
        }

        val defaultVideoId = videos
            .filter { (it.season ?: 0) > 0 }
            .sortedWith(compareBy({ it.season ?: Int.MAX_VALUE }, { it.episode ?: Int.MAX_VALUE }))
            .firstOrNull()
            ?.id
            ?: videos.firstOrNull()?.id

        return MetaDetails(
            id = key,
            type = "series",
            name = title,
            poster = detail.posterUrl,
            background = detail.backdropUrl ?: detail.posterUrl,
            logo = detail.logoUrl,
            description = detail.overview,
            releaseInfo = detail.firstAirDate?.takeIf { it.length >= 4 }?.substring(0, 4),
            status = detail.status,
            imdbRating = detail.voteAverage,
            genres = detail.genres.mapNotNull { it.name?.takeIf { name -> name.isNotBlank() } },
            cast = detail.cast.toMetaPersons(),
            defaultVideoId = defaultVideoId,
            seasonPosters = detail.seasons.mapNotNull { season ->
                val number = season.seasonNumber ?: return@mapNotNull null
                val poster = season.posterUrl ?: return@mapNotNull null
                number to poster
            }.toMap(),
            videos = videos,
            moreLikeThis = IdlixRepository.getRelated(key, "series")
                .mapNotNull { it.toMetaPreview() },
            moreLikeThisSource = null,
        )
    }

    private fun List<IdlixCastMember>.toMetaPersons(): List<MetaPerson> =
        mapNotNull { member ->
            val name = member.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            MetaPerson(
                name = name,
                role = member.character,
                photo = member.photoUrl,
                tmdbId = null,
            )
        }
}
