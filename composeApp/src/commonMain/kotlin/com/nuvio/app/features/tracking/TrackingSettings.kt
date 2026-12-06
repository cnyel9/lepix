package com.nuvio.app.features.tracking

import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Provider-neutral tracking source preferences.
 *
 * Implementasi asli tinggal di paket tracking (sebelumnya menumpang
 * TraktSettingsRepository di paket trakt). Payload tersimpan tetap dibaca
 * dari penyimpanan lama supaya pilihan pengguna tidak hilang.
 */
const val CONTINUE_WATCHING_DAYS_CAP_ALL = 0
const val DEFAULT_CONTINUE_WATCHING_DAYS_CAP = 60
const val MIN_CONTINUE_WATCHING_DAYS_CAP = 7
const val MAX_CONTINUE_WATCHING_DAYS_CAP = 365

val ContinueWatchingDaysOptions: List<Int> = listOf(
    14,
    30,
    DEFAULT_CONTINUE_WATCHING_DAYS_CAP,
    90,
    180,
    MAX_CONTINUE_WATCHING_DAYS_CAP,
    CONTINUE_WATCHING_DAYS_CAP_ALL,
)

fun normalizeContinueWatchingDaysCap(days: Int): Int =
    if (days == CONTINUE_WATCHING_DAYS_CAP_ALL) {
        CONTINUE_WATCHING_DAYS_CAP_ALL
    } else {
        days.coerceIn(MIN_CONTINUE_WATCHING_DAYS_CAP, MAX_CONTINUE_WATCHING_DAYS_CAP)
    }

@Serializable
enum class MoreLikeThisSourcePreference {
    TRAKT,
    TMDB,
    SIMKL;

    companion object {
        fun fromStorage(value: String?): MoreLikeThisSourcePreference =
            entries.firstOrNull { it.name == value } ?: DEFAULT_MORE_LIKE_THIS_SOURCE
    }
}

val DEFAULT_MORE_LIKE_THIS_SOURCE: MoreLikeThisSourcePreference = MoreLikeThisSourcePreference.TMDB

data class TrackingSettingsUiState(
    val watchProgressSource: WatchProgressSource = DEFAULT_WATCH_PROGRESS_SOURCE,
    val continueWatchingDaysCap: Int = DEFAULT_CONTINUE_WATCHING_DAYS_CAP,
    val librarySourceMode: LibrarySourceMode = DEFAULT_LIBRARY_SOURCE_MODE,
    val moreLikeThisSource: MoreLikeThisSourcePreference = DEFAULT_MORE_LIKE_THIS_SOURCE,
    val ratingSource: TrackingProviderId? = null,
)

@Serializable
private data class StoredTrackingSettings(
    val watchProgressSource: String? = null,
    val continueWatchingDaysCap: Int = DEFAULT_CONTINUE_WATCHING_DAYS_CAP,
    val librarySourceMode: String? = null,
    val moreLikeThisSource: String? = null,
    val ratingSource: String? = null,
)

object TrackingSettingsRepository {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _uiState = MutableStateFlow(TrackingSettingsUiState())
    val uiState: StateFlow<TrackingSettingsUiState> = _uiState.asStateFlow()

    private var hasLoaded = false

    fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        loadFromDisk()
    }

    fun clearLocalState() {
        hasLoaded = false
        _uiState.value = TrackingSettingsUiState()
    }

    fun setWatchProgressSource(
        source: WatchProgressSource,
        profileId: Int = ProfileRepository.activeProfileId,
    ) {
        ensureLoaded()
        if (_uiState.value.watchProgressSource == source) return
        val nextState = _uiState.value.copy(watchProgressSource = source)
        persist(nextState)
        val authState = AuthRepository.state.value
        if (authState is AuthState.Authenticated && !authState.isAnonymous) {
            ProfileSettingsWatchSourceOutbox.record(
                accountId = authState.userId,
                profileId = profileId,
                source = source,
            )
        }
        _uiState.value = nextState
    }

    fun setContinueWatchingDaysCap(days: Int) {
        ensureLoaded()
        val normalized = normalizeContinueWatchingDaysCap(days)
        if (_uiState.value.continueWatchingDaysCap == normalized) return
        _uiState.value = _uiState.value.copy(continueWatchingDaysCap = normalized)
        persist()
    }

    fun setLibrarySourceMode(mode: LibrarySourceMode) {
        ensureLoaded()
        if (_uiState.value.librarySourceMode == mode) return
        _uiState.value = _uiState.value.copy(librarySourceMode = mode)
        persist()
    }

    fun setMoreLikeThisSource(source: MoreLikeThisSourcePreference) {
        ensureLoaded()
        if (_uiState.value.moreLikeThisSource == source) return
        _uiState.value = _uiState.value.copy(moreLikeThisSource = source)
        persist()
    }

    fun setRatingSource(source: TrackingProviderId?) {
        ensureLoaded()
        if (_uiState.value.ratingSource == source) return
        _uiState.value = _uiState.value.copy(ratingSource = source)
        persist()
    }

    private fun loadFromDisk() {
        hasLoaded = true

        val payload = TrackingSettingsStorage.loadPayload().orEmpty().trim()
        if (payload.isEmpty()) {
            _uiState.value = TrackingSettingsUiState()
            return
        }

        val stored = runCatching {
            json.decodeFromString<StoredTrackingSettings>(payload)
        }.getOrNull()

        _uiState.value = if (stored != null) {
            TrackingSettingsUiState(
                watchProgressSource = WatchProgressSource.fromStorage(stored.watchProgressSource),
                continueWatchingDaysCap = normalizeContinueWatchingDaysCap(stored.continueWatchingDaysCap),
                librarySourceMode = librarySourceModeFromStorage(stored.librarySourceMode),
                moreLikeThisSource = MoreLikeThisSourcePreference.fromStorage(stored.moreLikeThisSource),
                ratingSource = TrackingProviderId.fromStorage(stored.ratingSource),
            )
        } else {
            TrackingSettingsUiState()
        }
    }

    private fun persist(state: TrackingSettingsUiState = _uiState.value) {
        TrackingSettingsStorage.savePayload(
            json.encodeToString(
                StoredTrackingSettings(
                    watchProgressSource = state.watchProgressSource.name,
                    continueWatchingDaysCap = state.continueWatchingDaysCap,
                    librarySourceMode = state.librarySourceMode.name,
                    moreLikeThisSource = state.moreLikeThisSource.name,
                    ratingSource = state.ratingSource?.storageId,
                ),
            ),
        )
    }
}
