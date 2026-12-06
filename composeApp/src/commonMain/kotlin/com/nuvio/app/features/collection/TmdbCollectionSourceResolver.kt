package com.nuvio.app.features.collection

import com.nuvio.app.features.catalog.CatalogPage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

object TmdbCollectionSourceResolver {
    suspend fun resolve(source: CollectionSource, page: Int = 1): CatalogPage =
        CatalogPage(items = emptyList(), rawItemCount = 0, nextSkip = null)

    suspend fun importMetadata(sourceType: TmdbCollectionSourceType, id: Int): TmdbSourceImportMetadata =
        TmdbSourceImportMetadata()

    suspend fun searchCompanies(query: String): List<TmdbCompanySearchResult> = emptyList()

    suspend fun searchCollections(query: String): List<TmdbCollectionSearchResult> = emptyList()

    suspend fun searchKeywords(query: String): Map<Int, String> = emptyMap()

    suspend fun genres(mediaType: TmdbCollectionMediaType): Map<Int, String> = emptyMap()

    fun parseTmdbId(input: String): Int? {
        val trimmed = input.trim()
        trimmed.toIntOrNull()?.let { return it }
        return Regex("""(?:list|collection|company|network|person)/(\d+)""")
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: Regex("""[?&]id=(\d+)""")
                .find(trimmed)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
    }

    fun presets(): List<TmdbPresetSource> = emptyList()
}

@Serializable
data class TmdbCompanySearchResult(
    val id: Int,
    val name: String? = null,
    @SerialName("origin_country") val originCountry: String? = null,
)

@Serializable
data class TmdbCollectionSearchResult(
    val id: Int,
    val name: String? = null,
    @SerialName("poster_path") val posterPath: String? = null,
    @SerialName("backdrop_path") val backdropPath: String? = null,
)
