package com.nuvio.app.features.idlix

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Pemetaan item IDLIX ke MetaPreview, dipakai bersama Home, Search, Discover,
 * layar Catalog, dan More Like This supaya normalisasi gambar dan id sama di
 * semua permukaan. Setiap pemetaan juga mendaftarkan id konten asli ke
 * IdlixPlaybackRegistry karena MetaPreview hanya membawa detailKey.
 */

private val idlixMappingJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

fun IdlixCatalogItem.toMetaPreview(): MetaPreview? {
    val title = title?.takeIf { it.isNotBlank() } ?: return null
    IdlixPlaybackRegistry.registerContent(detailKey, id)
    return MetaPreview(
        id = detailKey,
        type = if (isSeries) "series" else "movie",
        name = title,
        poster = posterUrl,
        banner = backdropUrl,
        description = null,
        releaseInfo = year,
        rawReleaseDate = releaseDate ?: firstAirDate,
        imdbRating = voteAverage,
        genres = genres.mapNotNull { it.name?.takeIf { name -> name.isNotBlank() } },
        landscapePoster = backdropUrl,
        runtime = runtime?.let { "$it min" },
    )
}

fun IdlixSearchItem.toMetaPreview(): MetaPreview? {
    val title = title?.takeIf { it.isNotBlank() } ?: return null
    IdlixPlaybackRegistry.registerContent(detailKey, id)
    return MetaPreview(
        id = detailKey,
        type = if (isSeries) "series" else "movie",
        name = title,
        poster = posterUrl,
        banner = backdropUrl,
        description = overview,
        releaseInfo = (releaseDate ?: firstAirDate)?.takeIf { it.length >= 4 }?.substring(0, 4),
        rawReleaseDate = releaseDate ?: firstAirDate,
        imdbRating = voteAverage,
        genres = genres,
        landscapePoster = backdropUrl,
    )
}

/**
 * Ekstraksi toleran untuk respons getHome dan getTrending yang bentuk JSON
 * persisnya belum terverifikasi dari jaringan Indonesia. Berjalan rekursif
 * (kedalaman terbatas) mengumpulkan semua array berisi objek berfield id,
 * lalu mencoba decode tiap elemen sebagai IdlixSearchItem, cadangan
 * IdlixCatalogItem. Elemen tanpa judul dibuang oleh pemetaan MetaPreview.
 */
fun extractIdlixMetaPreviews(root: JsonObject?, maxItems: Int = 60): List<MetaPreview> {
    if (root == null) return emptyList()
    val arrays = mutableListOf<JsonArray>()
    collectCandidateArrays(root, depth = 0, out = arrays)
    val seen = mutableSetOf<String>()
    val items = mutableListOf<MetaPreview>()
    for (array in arrays) {
        for (element in array) {
            val preview = decodePreview(element) ?: continue
            if (seen.add(preview.stableKey())) {
                items += preview
                if (items.size >= maxItems) return items
            }
        }
    }
    return items
}

private fun decodePreview(element: JsonElement): MetaPreview? {
    val obj = element as? JsonObject ?: return null
    if (!obj.containsKey("id")) return null
    runCatching {
        idlixMappingJson.decodeFromJsonElement(IdlixSearchItem.serializer(), obj)
    }.getOrNull()?.let { return it.toMetaPreview() }
    runCatching {
        idlixMappingJson.decodeFromJsonElement(IdlixCatalogItem.serializer(), obj)
    }.getOrNull()?.let { return it.toMetaPreview() }
    return null
}

private fun collectCandidateArrays(element: JsonElement, depth: Int, out: MutableList<JsonArray>) {
    if (depth > 3) return
    when (element) {
        is JsonArray -> {
            val objects = element.filterIsInstance<JsonObject>()
            if (objects.isNotEmpty() && objects.any { it.containsKey("id") && it.containsKey("title") }) {
                out += element
            }
            element.forEach { collectCandidateArrays(it, depth + 1, out) }
        }
        is JsonObject -> element.values.forEach { collectCandidateArrays(it, depth + 1, out) }
        else -> Unit
    }
}
