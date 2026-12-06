package com.nuvio.app.features.idlix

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

    suspend fun buildMeta(type: String, key: String): MetaDetails? {
        if (key.isBlank()) return null
        return try {
            when (type.trim().lowercase()) {
                "movie" -> buildMovieMeta(key)
                "series" -> buildSeriesMeta(key)
                else -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
    }

    private suspend fun buildMovieMeta(key: String): MetaDetails? {
        val detail = IdlixRepository.getMovieDetail(key) ?: return null
        val title = detail.title?.takeIf { it.isNotBlank() } ?: return null

        IdlixPlaybackRegistry.registerContent(key, detail.id)
        IdlixPlaybackRegistry.registerContent(detail.slug ?: detail.id, detail.id)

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
        val detail = IdlixRepository.getSeriesDetail(key) ?: return null
        val title = detail.title?.takeIf { it.isNotBlank() } ?: return null

        IdlixPlaybackRegistry.registerContent(key, detail.id)
        IdlixPlaybackRegistry.registerContent(detail.detailKey, detail.id)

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
            val response = IdlixRepository.getSeasonEpisodes(detail.detailKey, season)
                ?: continue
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
