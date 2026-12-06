package com.nuvio.app.features.idlix

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Model data API IDLIX, mengikuti bentuk JSON yang terverifikasi dari klien
 * samdgea/idlix-androidtv (model Kotlin mereka memakai nama properti camelCase
 * persis tanpa remapping, jadi nama field di sini sama dengan nama field JSON).
 *
 * Path gambar sering berupa path relatif TMDB: poster ditempel w342,
 * backdrop w1280, still episode w500, foto profil cast w185. Bila nilai sudah
 * diawali http, dipakai apa adanya.
 */

object IdlixImage {
    const val TMDB_BASE = "https://image.tmdb.org/t/p/"

    fun url(path: String?, size: String): String? {
        val raw = path?.takeIf { it.isNotBlank() } ?: return null
        if (raw.startsWith("http")) return raw
        return TMDB_BASE + size + if (raw.startsWith("/")) raw else "/$raw"
    }
}

/** API mengirim sebagian angka kadang sebagai number, kadang sebagai string. */
object FlexibleStringSerializer : KSerializer<String?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleString", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String? {
        val input = decoder as? JsonDecoder ?: return decoder.decodeString()
        val element = input.decodeJsonElement()
        if (element is JsonPrimitive) return element.contentOrNull
        return null
    }

    override fun serialize(encoder: Encoder, value: String?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(value)
    }
}

@Serializable
data class IdlixGenre(
    // Id genre tidak pernah dipakai sebagai angka di app; dibuat toleran
    // angka/string karena API ini memakai id UUID string di kontennya.
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String? = null,
    val name: String? = null,
    val slug: String? = null,
)

@Serializable
data class IdlixPagination(
    val page: Int? = null,
    val limit: Int? = null,
    val total: Int? = null,
    val totalPages: Int? = null,
)

@Serializable
data class IdlixPage<T>(
    val data: List<T> = emptyList(),
    val pagination: IdlixPagination? = null,
)

/** Item katalog gabungan untuk /movies dan /series (field khas masing masing dibuat nullable). */
@Serializable
data class IdlixCatalogItem(
    val id: String,
    val title: String? = null,
    val slug: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    /** Hanya movie. */
    val releaseDate: String? = null,
    /** Hanya series. */
    val firstAirDate: String? = null,
    @Serializable(with = FlexibleStringSerializer::class)
    val voteAverage: String? = null,
    val viewCount: Long? = null,
    /** Hanya movie. */
    val quality: String? = null,
    val country: String? = null,
    /** Hanya movie. */
    val runtime: Int? = null,
    val originalLanguage: String? = null,
    val contentType: String? = null,
    val genres: List<IdlixGenre> = emptyList(),
    val hasVideo: Boolean? = null,
    /** Hanya series. */
    val numberOfSeasons: Int? = null,
) {
    val isSeries: Boolean
        get() = contentType == "tv_series"

    /** Kunci navigasi detail: API memakai slug, id hanya cadangan (sesuai klien samdgea). */
    val detailKey: String
        get() = slug ?: id

    val posterUrl: String?
        get() = IdlixImage.url(posterPath, "w342")

    val backdropUrl: String?
        get() = IdlixImage.url(backdropPath, "w1280")

    val year: String?
        get() = (releaseDate ?: firstAirDate)?.takeIf { it.length >= 4 }?.substring(0, 4)
}

/** Item hasil /search: strukturnya beda dari katalog, genres di sini array string. */
@Serializable
data class IdlixSearchItem(
    val id: String,
    val contentType: String? = null,
    val title: String? = null,
    val originalTitle: String? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val releaseDate: String? = null,
    val firstAirDate: String? = null,
    val originalLanguage: String? = null,
    @Serializable(with = FlexibleStringSerializer::class)
    val voteAverage: String? = null,
    val viewCount: Long? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val quality: String? = null,
    val slug: String? = null,
    val numberOfSeasons: Int? = null,
    val commentCount: Int? = null,
) {
    val isSeries: Boolean
        get() = contentType == "tv_series"

    val detailKey: String
        get() = slug ?: id

    val posterUrl: String?
        get() = IdlixImage.url(posterPath, "w342")

    val backdropUrl: String?
        get() = IdlixImage.url(backdropPath, "w1280")
}

@Serializable
data class IdlixSearchResponse(
    val results: List<IdlixSearchItem> = emptyList(),
    val total: Int? = null,
    val order: String? = null,
)

@Serializable
data class IdlixCastMember(
    // Sama seperti IdlixGenre.id: toleran angka/string, tidak dipakai sebagai angka.
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String? = null,
    val name: String? = null,
    val character: String? = null,
    val profilePath: String? = null,
) {
    val photoUrl: String?
        get() = IdlixImage.url(profilePath, "w185")
}

/** Detail movie: respons flat tanpa bungkus data. */
@Serializable
data class IdlixMovieDetail(
    val id: String,
    val tmdbId: Long? = null,
    val imdbId: String? = null,
    val title: String? = null,
    val slug: String? = null,
    val originalTitle: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val releaseDate: String? = null,
    val duration: Int? = null,
    val runtime: Int? = null,
    @Serializable(with = FlexibleStringSerializer::class)
    val voteAverage: String? = null,
    val viewCount: Long? = null,
    val quality: String? = null,
    val country: String? = null,
    val genres: List<IdlixGenre> = emptyList(),
    val cast: List<IdlixCastMember> = emptyList(),
    val trailerUrl: String? = null,
) {
    val posterUrl: String?
        get() = IdlixImage.url(posterPath, "w342")

    val backdropUrl: String?
        get() = IdlixImage.url(backdropPath, "w1280")

    val runtimeMinutes: Int?
        get() = runtime ?: duration
}

@Serializable
data class IdlixSeason(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String? = null,
    val seasonNumber: Int? = null,
    val name: String? = null,
    val overview: String? = null,
    val posterPath: String? = null,
    val airDate: String? = null,
    val episodeCount: Int? = null,
) {
    val posterUrl: String?
        get() = IdlixImage.url(posterPath, "w342")
}

@Serializable
data class IdlixEpisode(
    /** ID ini yang dikirim ke play-info, bukan slug. */
    val id: String,
    @Serializable(with = FlexibleStringSerializer::class)
    val seasonId: String? = null,
    @Serializable(with = FlexibleStringSerializer::class)
    val tvSeriesId: String? = null,
    val episodeNumber: Int? = null,
    val name: String? = null,
    val overview: String? = null,
    val stillPath: String? = null,
    val airDate: String? = null,
    val runtime: Int? = null,
    @Serializable(with = FlexibleStringSerializer::class)
    val voteAverage: String? = null,
    val hasVideo: Boolean? = null,
) {
    val stillUrl: String?
        get() = IdlixImage.url(stillPath, "w500")
}

@Serializable
data class IdlixSeasonDetail(
    @Serializable(with = FlexibleStringSerializer::class)
    val id: String? = null,
    val seasonNumber: Int? = null,
    val name: String? = null,
    val overview: String? = null,
    val posterPath: String? = null,
    val episodes: List<IdlixEpisode> = emptyList(),
)

/** Bentuk respons endpoint /series/{id}/season/{n} sebagaimana dibaca gist: data.season.episodes[]. */
@Serializable
data class IdlixSeasonEpisodesResponse(
    val season: IdlixSeasonDetail? = null,
    val episodes: List<IdlixEpisode> = emptyList(),
) {
    val episodeList: List<IdlixEpisode>
        get() = season?.episodes?.takeIf { it.isNotEmpty() } ?: episodes
}

/** Detail series: respons flat, daftar season hanya dari field seasons. */
@Serializable
data class IdlixSeriesDetail(
    val id: String,
    val tmdbId: Long? = null,
    val imdbId: String? = null,
    val title: String? = null,
    val slug: String? = null,
    val originalTitle: String? = null,
    val overview: String? = null,
    val tagline: String? = null,
    val posterPath: String? = null,
    val backdropPath: String? = null,
    val logoPath: String? = null,
    val backdrops: List<String> = emptyList(),
    val firstAirDate: String? = null,
    val numberOfSeasons: Int? = null,
    val numberOfEpisodes: Int? = null,
    @Serializable(with = FlexibleStringSerializer::class)
    val voteAverage: String? = null,
    val viewCount: Long? = null,
    val country: String? = null,
    val status: String? = null,
    val genres: List<IdlixGenre> = emptyList(),
    val seasons: List<IdlixSeason> = emptyList(),
    val cast: List<IdlixCastMember> = emptyList(),
    val defaultSeason: IdlixSeasonDetail? = null,
) {
    val detailKey: String
        get() = slug ?: id

    val posterUrl: String?
        get() = IdlixImage.url(posterPath, "w342")

    val backdropUrl: String?
        get() = IdlixImage.url(backdropPath, "w1280")

    val logoUrl: String?
        get() = IdlixImage.url(logoPath, "w500")
}

/** Hasil getPopular("all"): gist menggabungkan dua daftar menjadi satu objek. */
data class IdlixPopularAll(
    val movies: List<IdlixCatalogItem>,
    val series: List<IdlixCatalogItem>,
)

/** Target objek untuk getStream, padanan objek item pada gist. */
data class IdlixTargetItem(
    val id: String,
    val contentType: String? = null,
    val episodeNumber: Int? = null,
    val seasonId: String? = null,
    val name: String? = null,
    val title: String? = null,
    val slug: String? = null,
)

/** Hasil parseTargetQuery pada gist. */
data class IdlixTargetQuery(
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
)

data class IdlixQuality(
    val quality: String,
    val bandwidth: Long? = null,
    val url: String,
)

data class IdlixSubtitle(
    val lang: String? = null,
    val label: String? = null,
    val url: String? = null,
)

/** Hasil akhir getStream, sama bentuknya dengan return gist. */
data class IdlixStream(
    val title: String,
    val videoId: String? = null,
    val masterManifest: String,
    val qualities: List<IdlixQuality> = emptyList(),
    val subtitles: List<IdlixSubtitle> = emptyList(),
    /** Redeem mengirim expiresAt sebagai string ISO; disimpan apa adanya seperti gist. */
    val expiresAt: String? = null,
    val ttlSeconds: Long? = null,
)

/**
 * Hasil download() versi tahap ini: padanan mode streamOnly pada gist.
 * Penulisan berkas MP4 menyusul pada tahap unduhan.
 */
data class IdlixDownloadSelection(
    val title: String,
    val filename: String,
    val qualities: List<IdlixQuality> = emptyList(),
    val subtitles: List<IdlixSubtitle> = emptyList(),
    val selectedUrl: String,
)
