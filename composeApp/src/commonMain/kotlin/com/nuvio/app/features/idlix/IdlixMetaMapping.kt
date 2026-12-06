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
    IdlixPlaybackRegistry.registerContent(detailKey, id, if (isSeries) "series" else "movie")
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
    IdlixPlaybackRegistry.registerContent(detailKey, id, if (isSeries) "series" else "movie")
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
 * Ekstraksi item konten dari payload getHome dan getTrending, setia gist.
 *
 * Di gist, getHome dan getTrending mengembalikan payload apa adanya dan
 * gist tidak membaca satu field pun dari keduanya, jadi bentuk seksinya
 * tidak ditentukan gist. Yang dipakai di sini hanyalah konvensi payload
 * yang gist baca sendiri di fungsi tetangganya:
 * - daftar dibungkus: search membaca data.results, sedangkan getPopular
 *   ("all"), getRelated, getCountries, dan getYears membaca data.data,
 *   jadi objek pembungkus dan objek seksi selalu dituruni, tidak pernah
 *   dibaca sebagai item;
 * - item konten adalah objek berfield sesuai model typed gist dan samdgea
 *   (id, title, slug, posterPath, backdropPath, contentType, voteAverage,
 *   releaseDate, firstAirDate).
 *
 * Aturannya: objek yang memuat array anak berisi objek (bentuk seksi,
 * koleksi, atau pembungkus daftar) WAJIB dilewati sebagai item dan hanya
 * dituruni isinya. Objek pembungkus item homepage ({"id": uuidPembungkus,
 * "contentType": ..., "content": {item asli}}) juga tidak pernah dibaca
 * sebagai item: yang dibaca adalah objek di field "content" nya, karena id
 * navigasi wajib slug item asli, bukan uuid pembungkus (terbukti dari
 * Diagnostik 0.1.3: endpoint detail menjawab 200 dengan slug, dan layar
 * detail yang membawa id bukan slug gagal). Objek tanpa array anak semacam
 * itu hanya dibaca sebagai item bila punya id dan minimal satu penanda
 * konten (posterPath, backdropPath, contentType, voteAverage, releaseDate,
 * firstAirDate). Objek lain dituruni generik.
 *
 * Satu titik asumsi yang tersisa: nama key array item di dalam seksi
 * homepage tidak terbaca dari gist, jadi penurunan dilakukan ke semua
 * nilai anak, bukan ke satu nama key tertentu. Bukti pendukung dari uji
 * 0.1.2: objek seksi yang tertangkap parser lama ("Featured",
 * "Trending Now", "Trending Indonesia") tampil sebagai kartu polos tanpa
 * poster, rating, dan tahun, artinya objek seksi tidak membawa penanda
 * konten, sedangkan item asli di payload yang sama terbaca lengkap.
 */
fun extractIdlixMetaPreviews(root: JsonObject?, maxItems: Int = 60): List<MetaPreview> {
    if (root == null) return emptyList()
    val seen = mutableSetOf<String>()
    val items = mutableListOf<MetaPreview>()
    collectContentItems(
        element = root,
        depth = 0,
        seen = seen,
        out = items,
        maxItems = maxItems,
    )
    return items
}

private fun collectContentItems(
    element: JsonElement,
    depth: Int,
    seen: MutableSet<String>,
    out: MutableList<MetaPreview>,
    maxItems: Int,
) {
    if (out.size >= maxItems || depth > IDLIX_EXTRACT_MAX_DEPTH) return
    when (element) {
        is JsonArray -> element.forEach { child ->
            collectContentItems(child, depth + 1, seen, out, maxItems)
        }
        is JsonObject -> {
            // Item homepage bisa terbungkus: {"id": uuidPembungkus,
            // "contentType": ..., "content": {item asli berslug}}. Pembungkus
            // BUKAN item (id nya bukan id konten dan tidak punya slug), jadi
            // jangan pernah dibaca sebagai item; turun ke "content" nya.
            // contentType pembungkus dipakai sebagai petunjuk tipe bila item
            // di dalamnya tidak membawanya.
            val wrapped = element["content"] as? JsonObject
            if (wrapped != null) {
                val inner = if (!wrapped.containsKey("contentType") && element.containsKey("contentType")) {
                    JsonObject(wrapped + ("contentType" to element.getValue("contentType")))
                } else {
                    wrapped
                }
                collectContentItems(inner, depth + 1, seen, out, maxItems)
                return
            }
            if (!hasChildObjectArray(element) && isContentObject(element)) {
                val preview = decodePreview(element)
                if (preview != null && seen.add(preview.stableKey())) {
                    out += preview
                }
                return
            }
            element.values.forEach { child ->
                collectContentItems(child, depth + 1, seen, out, maxItems)
            }
        }
        else -> Unit
    }
}

/**
 * Bentuk seksi/koleksi/pembungkus: punya field array yang elemennya objek,
 * di luar field daftar milik item konten sendiri (genres pada item katalog
 * berisi objek genre, cast dan seasons berisi objek pendukung, backdrops
 * berisi string). Array pada field field itu bukan daftar item mandiri.
 */
private fun hasChildObjectArray(obj: JsonObject): Boolean =
    obj.entries.any { (key, value) ->
        key !in IDLIX_ITEM_OWNED_ARRAY_KEYS &&
            value is JsonArray &&
            value.any { it is JsonObject }
    }

private fun isContentObject(obj: JsonObject): Boolean =
    obj.containsKey("id") && IDLIX_CONTENT_MARKER_KEYS.any { obj.containsKey(it) }

private fun decodePreview(element: JsonElement): MetaPreview? {
    val obj = element as? JsonObject ?: return null
    if (!obj.containsKey("id")) return null
    // Kedua bentuk dicoba sampai ada yang menghasilkan preview: decode yang
    // berhasil tapi tanpa judul (misalnya objek pembungkus) tidak boleh
    // menghalangi percobaan bentuk berikutnya.
    runCatching {
        idlixMappingJson.decodeFromJsonElement(IdlixSearchItem.serializer(), obj)
    }.getOrNull()?.toMetaPreview()?.let { return it }
    runCatching {
        idlixMappingJson.decodeFromJsonElement(IdlixCatalogItem.serializer(), obj)
    }.getOrNull()?.toMetaPreview()?.let { return it }
    return null
}

private const val IDLIX_EXTRACT_MAX_DEPTH = 8

private val IDLIX_CONTENT_MARKER_KEYS = listOf(
    "posterPath",
    "backdropPath",
    "contentType",
    "voteAverage",
    "releaseDate",
    "firstAirDate",
)

private val IDLIX_ITEM_OWNED_ARRAY_KEYS = setOf(
    "genres",
    "cast",
    "seasons",
    "backdrops",
)
