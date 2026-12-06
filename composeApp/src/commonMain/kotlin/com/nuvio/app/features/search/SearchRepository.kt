package com.nuvio.app.features.search

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.catalog.CatalogTarget
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.idlix.IdlixPlaybackRegistry
import com.nuvio.app.features.idlix.IdlixRepository
import com.nuvio.app.features.idlix.toMetaPreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

internal fun <T> canReuseRequestState(
    forceRefresh: Boolean,
    requestKey: T,
    cachedRequestKey: T?,
): Boolean = !forceRefresh && requestKey == cachedRequestKey

internal fun resolveDiscoverCatalog(
    sources: List<DiscoverCatalogOption>,
    preferredCatalogKey: String?,
    currentCatalogKey: String?,
): DiscoverCatalogOption? =
    sources.firstOrNull { it.key == preferredCatalogKey }
        ?: sources.firstOrNull { it.key == currentCatalogKey }
        ?: sources.firstOrNull()

object SearchRepository {
    private val log = Logger.withTag("SearchRepository")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
    private val _discoverUiState = MutableStateFlow(DiscoverUiState())
    val discoverUiState: StateFlow<DiscoverUiState> = _discoverUiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeDiscoverJob: Job? = null
    private var lastRequestKey: String? = null
    private var discoverSources: List<DiscoverCatalogOption> = emptyList()
    private var lastDiscoverRequestKey: String? = null
    private var discoverCache: List<MetaPreview> = emptyList()

    fun search(
        query: String,
        addons: List<ManagedAddon>,
        forceRefresh: Boolean = false,
    ) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            clear()
            return
        }

        val requestKey = buildString {
            append(normalizedQuery.lowercase())
            append('|')
            append("idlix")
        }
        if (canReuseRequestState(forceRefresh, requestKey, lastRequestKey)) return
        lastRequestKey = requestKey

        activeJob?.cancel()
        _uiState.value = SearchUiState(isLoading = true)

        activeJob = scope.launch {
            try {
                val parsed = IdlixRepository.parseTargetQuery(normalizedQuery)
                IdlixPlaybackRegistry.pendingTargetSeason = parsed.season
                IdlixPlaybackRegistry.pendingTargetEpisode = parsed.episode

                val previews = IdlixRepository.search(parsed.title.ifBlank { normalizedQuery })
                    .mapNotNull { item -> item.toMetaPreview() }

                val sections = mutableListOf<HomeCatalogSection>()
                listOf("movie" to "Film", "series" to "Series").forEach { (type, title) ->
                    val items = previews.filter { item -> item.type == type }
                    if (items.isEmpty()) return@forEach
                    sections += HomeCatalogSection(
                        key = "idlix:search:$type:${normalizedQuery.lowercase()}",
                        title = title,
                        subtitle = "IDLIX",
                        addonName = "IDLIX",
                        target = CatalogTarget.Idlix(
                            rowId = "search",
                            contentType = type,
                        ),
                        items = items,
                        availableItemCount = items.size,
                        hasMore = false,
                    )
                    // Penerbitan progresif: section yang sudah jadi tampil
                    // lebih dulu selagi section berikutnya disusun.
                    _uiState.value = SearchUiState(
                        isLoading = true,
                        sections = sections.toList(),
                    )
                }

                _uiState.value = SearchUiState(
                    isLoading = false,
                    sections = sections.toList(),
                    emptyStateReason = if (sections.isEmpty()) {
                        SearchEmptyStateReason.NoResults
                    } else {
                        null
                    },
                    errorMessage = null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log.e(error) { "IDLIX search failed query=$normalizedQuery" }
                _uiState.value = SearchUiState(
                    isLoading = false,
                    sections = emptyList(),
                    emptyStateReason = SearchEmptyStateReason.RequestFailed,
                    errorMessage = error.message,
                )
            }
        }
    }

    fun clear() {
        activeJob?.cancel()
        lastRequestKey = null
        _uiState.value = SearchUiState()
    }

    fun reset() {
        activeJob?.cancel()
        activeDiscoverJob?.cancel()
        lastRequestKey = null
        discoverSources = emptyList()
        lastDiscoverRequestKey = null
        discoverCache = emptyList()
        _uiState.value = SearchUiState()
        _discoverUiState.value = DiscoverUiState()
    }

    fun refreshDiscover(
        addons: List<ManagedAddon>,
        forceRefresh: Boolean = false,
    ) {
        val requestKey = "idlix:discover"
        if (canReuseRequestState(forceRefresh, requestKey, lastDiscoverRequestKey)) {
            val current = _discoverUiState.value
            log.d {
                "Reusing discover state type=${current.selectedType} catalog=${current.selectedCatalogKey} " +
                    "genre=${current.selectedGenre ?: "<all>"} items=${current.items.size} nextSkip=${current.nextSkip}"
            }
            return
        }
        lastDiscoverRequestKey = requestKey

        activeDiscoverJob?.cancel()
        val current = _discoverUiState.value
        _discoverUiState.value = current.copy(
            isLoading = true,
            emptyStateReason = null,
            errorMessage = null,
        )

        activeDiscoverJob = scope.launch {
            try {
                // Isi Discover adalah konten asli dari Popular dan Latest.
                // getTrending IDLIX terbukti (Diagnostik 0.1.3) hanya berisi
                // kata pencarian populer, jadi kata katanya hanya jadi saran
                // pencarian, tidak lagi dipetakan sebagai poster.
                val popularAll = IdlixRepository.getPopularAll(page = 1)
                val latestMovies = IdlixRepository.getLatestMovies(page = 1)?.data.orEmpty()
                val latestSeries = IdlixRepository.getLatestSeries(page = 1)?.data.orEmpty()
                val seenKeys = mutableSetOf<String>()
                val content = buildList {
                    (popularAll.movies + popularAll.series + latestMovies + latestSeries)
                        .forEach { item ->
                            val preview = item.toMetaPreview() ?: return@forEach
                            if (seenKeys.add(preview.stableKey())) add(preview)
                        }
                }
                discoverCache = content

                val trendingQueries = runCatching { IdlixRepository.getTrendingQueries() }
                    .getOrDefault(emptyList())

                val genreOptions = content
                    .flatMap { item -> item.genres }
                    .map { genre -> genre.trim() }
                    .filter { genre -> genre.isNotEmpty() }
                    .distinct()
                    .sorted()
                val option = DiscoverCatalogOption(
                    key = "idlix:discover",
                    addonName = "IDLIX",
                    manifestUrl = "",
                    type = "all",
                    catalogId = "discover",
                    catalogName = "Populer & Terbaru",
                    genreOptions = genreOptions,
                    genreRequired = false,
                    supportsPagination = false,
                )
                discoverSources = listOf(option)

                val typeOptions = listOf("all") + content
                    .map { item -> item.type }
                    .distinct()
                    .sortedBy { type -> type.typeSortKey() }
                val selectedType = current.selectedType
                    ?.takeIf { type -> typeOptions.contains(type) }
                    ?: "all"
                val selectedGenre = option.resolveGenreSelection(current.selectedGenre)
                val items = filteredDiscoverItems(
                    selectedType = selectedType,
                    selectedGenre = selectedGenre,
                )

                _discoverUiState.value = DiscoverUiState(
                    trendingQueries = trendingQueries,
                    typeOptions = typeOptions,
                    selectedType = selectedType,
                    catalogOptions = discoverSources,
                    selectedCatalogKey = option.key,
                    selectedGenre = selectedGenre,
                    items = items,
                    isLoading = false,
                    nextSkip = null,
                    emptyStateReason = if (items.isEmpty()) {
                        DiscoverEmptyStateReason.NoResults
                    } else {
                        null
                    },
                    errorMessage = null,
                )
                DiscoverSelectionStorage.saveCatalogKey(option.key)
                log.d { "Discover loaded items=${content.size} genres=${genreOptions.size} trending=${trendingQueries.size}" }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log.e(error) { "IDLIX discover failed" }
                val latest = _discoverUiState.value
                _discoverUiState.value = latest.copy(
                    items = emptyList(),
                    isLoading = false,
                    nextSkip = null,
                    emptyStateReason = DiscoverEmptyStateReason.RequestFailed,
                    errorMessage = error.message
                        ?: getString(Res.string.discover_empty_load_failed_message),
                )
            }
        }
    }

    fun selectDiscoverType(type: String) {
        val current = _discoverUiState.value
        if (current.selectedType == type) return

        val selectedCatalog = discoverSources.firstOrNull() ?: current.selectedCatalog ?: run {
            _discoverUiState.value = current.copy(
                selectedType = type,
                selectedGenre = null,
                items = filteredDiscoverItems(selectedType = type, selectedGenre = null),
                isLoading = false,
                nextSkip = null,
                emptyStateReason = if (discoverCache.isEmpty()) {
                    DiscoverEmptyStateReason.NoResults
                } else {
                    null
                },
                errorMessage = null,
            )
            return
        }

        val selectedGenre = selectedCatalog.resolveGenreSelection(null)
        val items = filteredDiscoverItems(
            selectedType = type,
            selectedGenre = selectedGenre,
        )
        _discoverUiState.value = current.copy(
            selectedType = type,
            catalogOptions = discoverSources,
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedGenre,
            items = items,
            isLoading = false,
            nextSkip = null,
            emptyStateReason = if (items.isEmpty()) DiscoverEmptyStateReason.NoResults else null,
            errorMessage = null,
        )
        DiscoverSelectionStorage.saveCatalogKey(selectedCatalog.key)
    }

    fun selectDiscoverCatalog(catalogKey: String) {
        val current = _discoverUiState.value
        if (current.selectedCatalogKey == catalogKey) return

        val selectedCatalog = discoverSources.firstOrNull { it.key == catalogKey }
            ?: current.catalogOptions.firstOrNull { it.key == catalogKey }
            ?: return
        val selectedGenre = selectedCatalog.resolveGenreSelection(null)
        val items = filteredDiscoverItems(
            selectedType = current.selectedType,
            selectedGenre = selectedGenre,
        )
        _discoverUiState.value = current.copy(
            catalogOptions = discoverSources.ifEmpty { current.catalogOptions },
            selectedCatalogKey = selectedCatalog.key,
            selectedGenre = selectedGenre,
            items = items,
            isLoading = false,
            nextSkip = null,
            emptyStateReason = if (items.isEmpty()) DiscoverEmptyStateReason.NoResults else null,
            errorMessage = null,
        )
        DiscoverSelectionStorage.saveCatalogKey(selectedCatalog.key)
    }

    fun selectDiscoverGenre(genre: String?) {
        val current = _discoverUiState.value
        val selectedCatalog = current.selectedCatalog ?: return
        val normalizedGenre = selectedCatalog.resolveGenreSelection(genre)
        if (current.selectedGenre == normalizedGenre) return

        val items = filteredDiscoverItems(
            selectedType = current.selectedType,
            selectedGenre = normalizedGenre,
        )
        _discoverUiState.value = current.copy(
            selectedGenre = normalizedGenre,
            items = items,
            isLoading = false,
            nextSkip = null,
            emptyStateReason = if (items.isEmpty()) DiscoverEmptyStateReason.NoResults else null,
            errorMessage = null,
        )
    }

    fun loadMoreDiscover() {
        val current = _discoverUiState.value
        // Konten Discover IDLIX dimuat sekali penuh ke cache lokal dan
        // nextSkip selalu null, jadi tidak ada halaman lanjutan yang dimuat.
        if (current.isLoading || current.nextSkip == null) return
    }

    private fun filteredDiscoverItems(
        selectedType: String?,
        selectedGenre: String?,
    ): List<MetaPreview> =
        discoverCache
            .filter { item ->
                selectedType == null || selectedType == "all" || item.type == selectedType
            }
            .filter { item ->
                selectedGenre == null || item.genres.contains(selectedGenre)
            }
}

private fun DiscoverCatalogOption.resolveGenreSelection(requestedGenre: String?): String? =
    when {
        genreOptions.isEmpty() -> null
        requestedGenre != null && genreOptions.contains(requestedGenre) -> requestedGenre
        genreRequired -> genreOptions.firstOrNull()
        else -> null
    }

private fun String.typeSortKey(): String =
    when (lowercase()) {
        "movie" -> "0_movie"
        "series" -> "1_series"
        "anime" -> "2_anime"
        else -> "9_$this"
    }
