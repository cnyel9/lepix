package com.nuvio.app.features.collection

import com.nuvio.app.features.catalog.CatalogPage

data class TraktPublicListImportMetadata(
    val title: String? = null,
    val coverImageUrl: String? = null,
    val traktListId: Long? = null,
)

data class TraktPublicListSearchResult(
    val traktListId: Long,
    val title: String,
    val subtitle: String,
    val coverImageUrl: String? = null,
    val sortBy: String? = null,
    val sortHow: String? = null,
)

object TraktPublicListSourceResolver {
    const val PAGE_LIMIT = 50

    suspend fun resolve(source: CollectionSource, page: Int = 1): CatalogPage =
        CatalogPage(items = emptyList(), rawItemCount = 0, nextSkip = null)

    suspend fun listImportMetadata(input: String): TraktPublicListImportMetadata =
        TraktPublicListImportMetadata(traktListId = parseTraktListId(input))

    suspend fun searchPublicLists(query: String): List<TraktPublicListSearchResult> = emptyList()

    suspend fun trendingPublicLists(): List<TraktPublicListSearchResult> = emptyList()

    suspend fun popularPublicLists(): List<TraktPublicListSearchResult> = emptyList()

    fun parseTraktListId(input: String): Long? =
        input.trim().toLongOrNull()
            ?: Regex("""(\d+)""").findAll(input.trim()).lastOrNull()?.value?.toLongOrNull()
}
