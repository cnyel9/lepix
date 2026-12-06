package com.nuvio.app.features.catalog

import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.features.home.HomeCatalogParser
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.idlix.IdlixCatalogItem
import com.nuvio.app.features.idlix.IdlixPage
import com.nuvio.app.features.idlix.IdlixRepository
import com.nuvio.app.features.idlix.extractIdlixMetaPreviews
import com.nuvio.app.features.idlix.toMetaPreview
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val CATALOG_PAGE_SIZE = 100
private const val DUPLICATE_CATALOG_PAGE_ADVANCE_LIMIT = 3

data class CatalogPage(
    val items: List<MetaPreview>,
    val rawItemCount: Int,
    val nextSkip: Int?,
)

data class CatalogPaginationState(
    val nextSkip: Int?,
    val consecutiveDuplicatePages: Int = 0,
)

private val inflightMutex = Mutex()
private val inflightRequestScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
private val inflightRequests = mutableMapOf<CatalogFetchKey, CompletableDeferred<String>>()

private suspend fun deduplicatedHttpGetText(
    url: String,
    forceRefresh: Boolean,
): String {
    val requestKey = CatalogFetchKey(
        url = url,
        forceRefresh = forceRefresh,
    )
    val deferred = inflightMutex.withLock {
        inflightRequests[requestKey] ?: CompletableDeferred<String>().also { created ->
            inflightRequests[requestKey] = created
            inflightRequestScope.launch {
                try {
                    created.complete(
                        fetchAddonResponseText(
                            url = url,
                            forceRefresh = forceRefresh,
                        ),
                    )
                } catch (error: Throwable) {
                    created.completeExceptionally(error)
                } finally {
                    inflightMutex.withLock {
                        if (inflightRequests[requestKey] === created) {
                            inflightRequests.remove(requestKey)
                        }
                    }
                }
            }
        }
    }

    return deferred.await()
}

suspend fun fetchCatalogPage(
    manifestUrl: String,
    type: String,
    catalogId: String,
    genre: String? = null,
    search: String? = null,
    skip: Int? = null,
    maxItems: Int? = null,
    forceRefresh: Boolean = false,
): CatalogPage {
    val url = buildCatalogUrl(
        manifestUrl = manifestUrl,
        type = type,
        catalogId = catalogId,
        genre = genre,
        search = search,
        skip = skip,
    )
    val payload = deduplicatedHttpGetText(
        url = url,
        forceRefresh = forceRefresh,
    )
    val parsed = HomeCatalogParser.parseCatalogResponse(
        payload = payload,
        maxItems = maxItems,
    )
    val nextSkip = if (parsed.rawItemCount > 0) {
        (skip ?: 0) + parsed.rawItemCount
    } else {
        null
    }
    return CatalogPage(
        items = parsed.items,
        rawItemCount = parsed.rawItemCount,
        nextSkip = nextSkip,
    )
}

private const val IDLIX_DEFAULT_PAGE_LIMIT = 20

/**
 * Limit halaman terakhir yang diketahui per rowId IDLIX. Diisi dari
 * pagination.limit respons; bila respons tidak membawa limit, ukuran data
 * halaman pertama dipakai sebagai cadangan dan tidak ditimpa halaman
 * berikutnya yang mungkin lebih pendek.
 */
private val idlixPageLimits = mutableMapOf<String, Int>()

suspend fun fetchIdlixCatalogPage(
    rowId: String,
    type: String,
    skip: Int? = null,
    maxItems: Int? = null,
    forceRefresh: Boolean = false,
): CatalogPage {
    // IdlixRepository tidak punya lapisan cache sendiri, jadi forceRefresh
    // diterima demi kesetaraan tanda tangan dengan fetchCatalogPage.
    when (rowId) {
        "home" -> {
            val items = extractIdlixMetaPreviews(
                root = IdlixRepository.getHome(),
                maxItems = maxItems ?: 60,
            )
            return CatalogPage(
                items = items,
                rawItemCount = items.size,
                nextSkip = null,
            )
        }

        "trending" -> {
            val items = extractIdlixMetaPreviews(
                root = IdlixRepository.getTrending(),
                maxItems = maxItems ?: 60,
            )
            return CatalogPage(
                items = items,
                rawItemCount = items.size,
                nextSkip = null,
            )
        }
    }

    val knownLimit = idlixPageLimits[rowId] ?: IDLIX_DEFAULT_PAGE_LIMIT
    val page = (skip ?: 0) / knownLimit + 1
    val idlixPage: IdlixPage<IdlixCatalogItem>? = when (rowId) {
        "popular-movie" -> IdlixRepository.getPopular("movie", page)
        "popular-series" -> IdlixRepository.getPopular("series", page)
        "latest-movie" -> IdlixRepository.getLatestMovies(page)
        "latest-series" -> IdlixRepository.getLatestSeries(page)
        else -> null
    } ?: return CatalogPage(
        items = emptyList(),
        rawItemCount = 0,
        nextSkip = null,
    )

    val rawItemCount = idlixPage.data.size
    val responseLimit = idlixPage.pagination?.limit?.takeIf { it > 0 }
    if (responseLimit != null) {
        idlixPageLimits[rowId] = responseLimit
    } else if (rowId !in idlixPageLimits && rawItemCount > 0) {
        idlixPageLimits[rowId] = rawItemCount
    }
    val limit = idlixPageLimits[rowId] ?: knownLimit

    val totalPages = idlixPage.pagination?.totalPages
    val nextSkip = when {
        totalPages != null -> if (page < totalPages) (skip ?: 0) + rawItemCount else null
        rawItemCount > 0 && rawItemCount >= limit -> (skip ?: 0) + rawItemCount
        else -> null
    }

    val mapped = dedupeCatalogItems(
        idlixPage.data.mapNotNull { item -> item.toMetaPreview() },
    )
    return CatalogPage(
        items = if (maxItems != null) mapped.take(maxItems) else mapped,
        rawItemCount = rawItemCount,
        nextSkip = nextSkip,
    )
}

private data class CatalogFetchKey(
    val url: String,
    val forceRefresh: Boolean,
)

fun AddonCatalog.supportsPagination(): Boolean =
    extra.any { property -> property.name.equals("skip", ignoreCase = true) }

fun nextCatalogPaginationState(
    supportsPagination: Boolean,
    requestedSkip: Int,
    page: CatalogPage,
    loadedNewItems: Boolean,
    consecutiveDuplicatePages: Int,
): CatalogPaginationState {
    if (!supportsPagination || page.rawItemCount <= 0 || page.nextSkip == null) {
        return CatalogPaginationState(nextSkip = null)
    }
    if (loadedNewItems) {
        return CatalogPaginationState(nextSkip = page.nextSkip)
    }

    val duplicatePages = consecutiveDuplicatePages + 1
    val advancedSkip = if (page.nextSkip > requestedSkip) {
        page.nextSkip
    } else {
        requestedSkip + page.rawItemCount.coerceAtLeast(1)
    }
    return if (duplicatePages < DUPLICATE_CATALOG_PAGE_ADVANCE_LIMIT && advancedSkip > requestedSkip) {
        CatalogPaginationState(
            nextSkip = advancedSkip,
            consecutiveDuplicatePages = duplicatePages,
        )
    } else {
        CatalogPaginationState(
            nextSkip = null,
            consecutiveDuplicatePages = duplicatePages,
        )
    }
}

fun mergeCatalogItems(
    existing: List<MetaPreview>,
    incoming: List<MetaPreview>,
): List<MetaPreview> {
    if (incoming.isEmpty()) return existing
    val seen = existing.mapTo(mutableSetOf()) { item -> item.stableKey() }
    return buildList(existing.size + incoming.size) {
        addAll(existing)
        incoming.forEach { item ->
            val key = item.stableKey()
            if (seen.add(key)) {
                add(item)
            }
        }
    }
}

fun dedupeCatalogItems(items: List<MetaPreview>): List<MetaPreview> {
    if (items.size < 2) return items
    val seen = mutableSetOf<String>()
    return buildList(items.size) {
        items.forEach { item ->
            if (seen.add(item.stableKey())) {
                add(item)
            }
        }
    }
}

internal fun buildCatalogUrl(
    manifestUrl: String,
    type: String,
    catalogId: String,
    genre: String?,
    search: String?,
    skip: Int?,
): String {
    val extraParts = buildList {
        if (!search.isNullOrBlank()) add("search=${search.encodeCatalogExtra()}")
        if (!genre.isNullOrBlank()) add("genre=${genre.encodeCatalogExtra()}")
        if (skip != null && skip > 0) add("skip=$skip")
    }

    return buildAddonResourceUrl(
        manifestUrl = manifestUrl,
        resource = "catalog",
        type = type,
        id = catalogId,
        extraPathSegment = extraParts.joinToString(separator = "&").ifBlank { null },
    )
}

private fun String.encodeCatalogExtra(): String =
    buildString {
        encodeToByteArray().forEach { byte ->
            val value = byte.toInt() and 0xFF
            val char = value.toChar()
            if (
                char in 'a'..'z' ||
                char in 'A'..'Z' ||
                char in '0'..'9' ||
                char == '-' ||
                char == '_' ||
                char == '.' ||
                char == '~'
            ) {
                append(char)
            } else {
                append('%')
                append(HEX[value shr 4])
                append(HEX[value and 0x0F])
            }
        }
    }

private val HEX = "0123456789ABCDEF"
