package com.nuvio.app.features.idlix

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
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

/** API mengirim sebagian angka kadang sebagai number, kadang sebagai string angka. */
object FlexibleIntSerializer : KSerializer<Int?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleInt", PrimitiveKind.INT)

    override fun deserialize(decoder: Decoder): Int? {
        val input = decoder as? JsonDecoder
            ?: return runCatching { decoder.decodeInt() }.getOrNull()
        val element = input.decodeJsonElement()
        val content = (element as? JsonPrimitive)?.contentOrNull
            ?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return content.toIntOrNull() ?: content.toDoubleOrNull()?.toInt()
    }

    override fun serialize(encoder: Encoder, value: Int?) {
        if (value == null) encoder.encodeNull() else encoder.encodeInt(value)
    }
}

/** Pasangan FlexibleIntSerializer untuk field Long. */
object FlexibleLongSerializer : KSerializer<Long?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("FlexibleLong", PrimitiveKind.LONG)

    override fun deserialize(decoder: Decoder): Long? {
        val input = decoder as? JsonDecoder
            ?: return runCatching { decoder.decodeLong() }.getOrNull()
        val element = input.decodeJsonElement()
        val content = (element as? JsonPrimitive)?.contentOrNull
            ?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return content.toLongOrNull() ?: content.toDoubleOrNull()?.toLong()
    }

    override fun serialize(encoder: Encoder, value: Long?) {
        if (value == null) encoder.encodeNull() else encoder.encodeLong(value)
    }
}

/**
 * genres di API ini tidak konsisten bentuknya: katalog mengirim objek
 * {id, name}, search mengirim array string, dan adapter acuan gist juga
 * membaca bentuk string CSV. Serializer ini menerima ketiganya: elemen
 * string menjadi nama genre, elemen objek didecode sebagai IdlixGenre.
 */
object IdlixGenreListSerializer : KSerializer<List<IdlixGenre>> {
    private val listSerializer = ListSerializer(IdlixGenre.serializer())

    override val descriptor: SerialDescriptor = listSerializer.descriptor

    override fun deserialize(decoder: Decoder): List<IdlixGenre> {
        val input = decoder as? JsonDecoder ?: return emptyList()
        return decodeGenres(input.decodeJsonElement(), input.json)
    }

    override fun serialize(encoder: Encoder, value: List<IdlixGenre>) {
        listSerializer.serialize(encoder, value)
    }

    private fun decodeGenres(element: JsonElement, json: Json): List<IdlixGenre> =
        when (element) {
            is JsonNull -> emptyList()
            is JsonPrimitive -> namesFromText(element.contentOrNull)
            is JsonObject -> decodeGenreObject(element, json)?.let { listOf(it) } ?: emptyList()
            is JsonArray -> element.flatMap { item ->
                when (item) {
                    is JsonPrimitive ->
                        if (item.isString) namesFromText(item.contentOrNull) else emptyList()
                    is JsonObject ->
                        decodeGenreObject(item, json)?.let { listOf(it) } ?: emptyList()
                    else -> emptyList()
                }
            }
            else -> emptyList()
        }

    private fun namesFromText(text: String?): List<IdlixGenre> =
        text?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.map { IdlixGenre(name = it) }
            ?: emptyList()

    private fun decodeGenreObject(element: JsonObject, json: Json): IdlixGenre? =
        runCatching { json.decodeFromJsonElement(IdlixGenre.serializer(), element) }.getOrNull()
}

/**
 * backdrops series bisa berupa array string path, atau array objek ala
 * TMDB ({filePath, ...}). Serializer ini menormalkan keduanya menjadi
 * daftar path string.
 */
object IdlixBackdropListSerializer : KSerializer<List<String>> {
    private val listSerializer = ListSerializer(String.serializer())

    override val descriptor: SerialDescriptor = listSerializer.descriptor

    override fun deserialize(decoder: Decoder): List<String> {
        val input = decoder as? JsonDecoder ?: return emptyList()
        return when (val element = input.decodeJsonElement()) {
            is JsonNull -> emptyList()
            is JsonPrimitive ->
                element.contentOrNull?.takeIf { element.isString }?.let { listOf(it) } ?: emptyList()
            is JsonObject -> pathFrom(element)?.let { listOf(it) } ?: emptyList()
            is JsonArray -> element.mapNotNull { pathFrom(it) }
            else -> emptyList()
        }
    }

    override fun serialize(encoder: Encoder, value: List<String>) {
        listSerializer.serialize(encoder, value)
    }

    private fun pathFrom(element: JsonElement): String? =
        when (element) {
            is JsonPrimitive -> element.contentOrNull?.takeIf { element.isString }
            is JsonObject -> listOf("filePath", "file_path", "path", "url", "src")
                .firstNotNullOfOrNull { key ->
                    (element[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                }
            else -> null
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
    @Serializable(with = FlexibleIntSerializer::class)
    val runtime: Int? = null,
    val originalLanguage: String? = null,
    val contentType: String? = null,
    val genres: List<IdlixGenre> = emptyList(),
    val hasVideo: Boolean? = null,
    /** Hanya series. */
    @Serializable(with = FlexibleIntSerializer::class)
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
    @Serializable(with = FlexibleIntSerializer::class)
    val numberOfSeasons: Int? = null,
    @Serializable(with = FlexibleIntSerializer::class)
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
    @Serializable(with = FlexibleIntSerializer::class)
    val duration: Int? = null,
    @Serializable(with = FlexibleIntSerializer::class)
    val runtime: Int? = null,
    @Serializable(with = FlexibleStringSerializer::class)
    val voteAverage: String? = null,
    @Serializable(with = FlexibleLongSerializer::class)
    val viewCount: Long? = null,
    val quality: String? = null,
    val country: String? = null,
    @Serializable(with = IdlixGenreListSerializer::class)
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
    @Serializable(with = FlexibleIntSerializer::class)
    val seasonNumber: Int? = null,
    val name: String? = null,
    val overview: String? = null,
    val posterPath: String? = null,
    val airDate: String? = null,
    @Serializable(with = FlexibleIntSerializer::class)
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
    @Serializable(with = FlexibleIntSerializer::class)
    val episodeNumber: Int? = null,
    val name: String? = null,
    val overview: String? = null,
    val stillPath: String? = null,
    val airDate: String? = null,
    @Serializable(with = FlexibleIntSerializer::class)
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
    @Serializable(with = FlexibleIntSerializer::class)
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
    @Serializable(with = IdlixBackdropListSerializer::class)
    val backdrops: List<String> = emptyList(),
    val firstAirDate: String? = null,
    @Serializable(with = FlexibleIntSerializer::class)
    val numberOfSeasons: Int? = null,
    @Serializable(with = FlexibleIntSerializer::class)
    val numberOfEpisodes: Int? = null,
    @Serializable(with = FlexibleStringSerializer::class)
    val voteAverage: String? = null,
    @Serializable(with = FlexibleLongSerializer::class)
    val viewCount: Long? = null,
    val country: String? = null,
    val status: String? = null,
    @Serializable(with = IdlixGenreListSerializer::class)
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
