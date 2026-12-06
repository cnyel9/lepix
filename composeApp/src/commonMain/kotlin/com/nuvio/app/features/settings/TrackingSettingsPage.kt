package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.library.LibrarySourceMode
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tracking.ContinueWatchingDaysOptions
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.TrackingSettingsUiState
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.tracking.normalizeContinueWatchingDaysCap
import com.nuvio.app.features.tracking.CONTINUE_WATCHING_DAYS_CAP_ALL
import com.nuvio.app.features.watchprogress.WatchProgressSourceCoordinator
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.settings_tracking_data_sources
import nuvio.composeapp.generated.resources.settings_tracking_progress_refresh_failed
import nuvio.composeapp.generated.resources.settings_tracking_viewing_discovery
import nuvio.composeapp.generated.resources.tracking_watch_progress_dialog_subtitle
import nuvio.composeapp.generated.resources.trakt_all_history
import nuvio.composeapp.generated.resources.trakt_continue_watching_subtitle
import nuvio.composeapp.generated.resources.trakt_continue_watching_window
import nuvio.composeapp.generated.resources.trakt_cw_window_subtitle
import nuvio.composeapp.generated.resources.trakt_cw_window_title
import nuvio.composeapp.generated.resources.trakt_days_format
import nuvio.composeapp.generated.resources.trakt_library_source_dialog_subtitle
import nuvio.composeapp.generated.resources.trakt_library_source_dialog_title
import nuvio.composeapp.generated.resources.trakt_library_source_nuvio
import nuvio.composeapp.generated.resources.trakt_library_source_subtitle
import nuvio.composeapp.generated.resources.trakt_library_source_title
import nuvio.composeapp.generated.resources.trakt_watch_progress_dialog_title
import nuvio.composeapp.generated.resources.trakt_watch_progress_source_nuvio
import nuvio.composeapp.generated.resources.trakt_watch_progress_subtitle
import nuvio.composeapp.generated.resources.trakt_watch_progress_title
import org.jetbrains.compose.resources.stringResource

/**
 * LePix hanya memakai sumber lokal: library dari penyimpanan perangkat dan
 * progres tontonan dari sinkronisasi bawaan. Provider eksternal (Trakt,
 * Simkl, MDBList) sudah dicabut, jadi halaman ini tinggal menampilkan
 * pilihan lokal beserta jendela Continue Watching.
 */
internal fun LazyListScope.trackingSettingsContent(
    isTablet: Boolean,
    settingsUiState: TrackingSettingsUiState,
) {
    item {
        SettingsSection(
            title = stringResource(Res.string.settings_tracking_data_sources),
            isTablet = isTablet,
        ) {
            TrackingDataSources(
                isTablet = isTablet,
                settingsUiState = settingsUiState,
            )
        }
    }

    item {
        SettingsSection(
            title = stringResource(Res.string.settings_tracking_viewing_discovery),
            isTablet = isTablet,
        ) {
            TrackingViewingAndDiscovery(
                isTablet = isTablet,
                settingsUiState = settingsUiState,
            )
        }
    }
}

private enum class TrackingDataPicker {
    LIBRARY,
    WATCH_PROGRESS,
    CONTINUE_WATCHING,
}

@Composable
private fun TrackingDataSources(
    isTablet: Boolean,
    settingsUiState: TrackingSettingsUiState,
) {
    var activePickerName by rememberSaveable { mutableStateOf<String?>(null) }
    val activePicker = activePickerName?.let(TrackingDataPicker::valueOf)
    val scope = rememberCoroutineScope()
    val transitionState by remember {
        WatchProgressSourceCoordinator.ensureStarted()
        WatchProgressSourceCoordinator.uiState
    }.collectAsStateWithLifecycle()

    SettingsGroup(isTablet = isTablet) {
        TrackingPreferenceActionRow(
            title = stringResource(Res.string.trakt_library_source_title),
            description = stringResource(Res.string.trakt_library_source_subtitle),
            value = librarySourceModeLabel(settingsUiState.librarySourceMode),
            isTablet = isTablet,
            onClick = { activePickerName = TrackingDataPicker.LIBRARY.name },
        )
        SettingsGroupDivider(isTablet = isTablet)
        TrackingPreferenceActionRow(
            title = stringResource(Res.string.trakt_watch_progress_title),
            description = stringResource(Res.string.trakt_watch_progress_subtitle),
            value = watchProgressSourceLabel(settingsUiState.watchProgressSource),
            isLoading = transitionState.isRefreshing,
            isTablet = isTablet,
            onClick = { activePickerName = TrackingDataPicker.WATCH_PROGRESS.name },
        )
        if (transitionState.lastRefreshSucceeded == false && !transitionState.isRefreshing) {
            SettingsGroupDivider(isTablet = isTablet)
            TrackingInlineErrorRow(
                isTablet = isTablet,
                message = stringResource(Res.string.settings_tracking_progress_refresh_failed),
                onRetry = {
                    scope.launch {
                        WatchProgressSourceCoordinator.refreshActiveSource(ProfileRepository.activeProfileId)
                    }
                },
            )
        }
    }

    when (activePicker) {
        TrackingDataPicker.LIBRARY -> TrackingAdaptivePicker(
            isTablet = isTablet,
            title = stringResource(Res.string.trakt_library_source_dialog_title),
            subtitle = stringResource(Res.string.trakt_library_source_dialog_subtitle),
            selectedValue = LibrarySourceMode.LOCAL,
            options = librarySourceOptions(),
            onSelected = TrackingSettingsRepository::setLibrarySourceMode,
            onDismiss = { activePickerName = null },
        )
        TrackingDataPicker.WATCH_PROGRESS -> TrackingAdaptivePicker(
            isTablet = isTablet,
            title = stringResource(Res.string.trakt_watch_progress_dialog_title),
            subtitle = stringResource(Res.string.tracking_watch_progress_dialog_subtitle),
            selectedValue = WatchProgressSource.NUVIO_SYNC,
            options = watchProgressSourceOptions(),
            onSelected = { source ->
                scope.launch {
                    WatchProgressSourceCoordinator.selectSource(
                        profileId = ProfileRepository.activeProfileId,
                        source = source,
                    )
                }
            },
            onDismiss = { activePickerName = null },
        )
        TrackingDataPicker.CONTINUE_WATCHING -> TrackingAdaptivePicker(
            isTablet = isTablet,
            title = stringResource(Res.string.trakt_cw_window_title),
            subtitle = stringResource(Res.string.trakt_cw_window_subtitle),
            selectedValue = normalizeContinueWatchingDaysCap(settingsUiState.continueWatchingDaysCap),
            options = continueWatchingOptions(),
            onSelected = TrackingSettingsRepository::setContinueWatchingDaysCap,
            onDismiss = { activePickerName = null },
        )
        null -> Unit
    }
}

@Composable
private fun TrackingViewingAndDiscovery(
    isTablet: Boolean,
    settingsUiState: TrackingSettingsUiState,
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }

    SettingsGroup(isTablet = isTablet) {
        TrackingPreferenceActionRow(
            title = stringResource(Res.string.trakt_continue_watching_window),
            description = stringResource(Res.string.trakt_continue_watching_subtitle),
            value = continueWatchingDaysCapLabel(settingsUiState.continueWatchingDaysCap),
            isTablet = isTablet,
            onClick = { showPicker = true },
        )
    }

    if (showPicker) {
        TrackingAdaptivePicker(
            isTablet = isTablet,
            title = stringResource(Res.string.trakt_cw_window_title),
            subtitle = stringResource(Res.string.trakt_cw_window_subtitle),
            selectedValue = normalizeContinueWatchingDaysCap(settingsUiState.continueWatchingDaysCap),
            options = continueWatchingOptions(),
            onSelected = TrackingSettingsRepository::setContinueWatchingDaysCap,
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun TrackingPreferenceActionRow(
    title: String,
    description: String,
    value: String,
    isTablet: Boolean,
    onClick: () -> Unit,
    supportingMessage: String? = null,
    isLoading: Boolean = false,
    enabled: Boolean = true,
) {
    val tokens = MaterialTheme.nuvio
    SettingsNavigationRow(
        title = title,
        description = listOfNotNull(
            description,
            supportingMessage?.takeIf(String::isNotBlank),
        ).joinToString("\n"),
        enabled = enabled,
        isTablet = isTablet,
        trailingContent = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLoading) {
                    NuvioLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.accent,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        onClick = onClick,
    )
}

@Composable
private fun TrackingInlineErrorRow(
    isTablet: Boolean,
    message: String,
    onRetry: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (isTablet) 20.dp else 16.dp,
                vertical = if (isTablet) 14.dp else 12.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.colors.danger,
        )
        TextButton(onClick = onRetry) {
            Text(stringResource(Res.string.action_retry))
        }
    }
}

@Composable
private fun librarySourceOptions(): List<TrackingPickerOption<LibrarySourceMode>> = listOf(
    TrackingPickerOption(
        value = LibrarySourceMode.LOCAL,
        title = stringResource(Res.string.trakt_library_source_nuvio),
        description = stringResource(Res.string.trakt_library_source_subtitle),
    ),
)

@Composable
private fun watchProgressSourceOptions(): List<TrackingPickerOption<WatchProgressSource>> = listOf(
    TrackingPickerOption(
        value = WatchProgressSource.NUVIO_SYNC,
        title = stringResource(Res.string.trakt_watch_progress_source_nuvio),
        description = stringResource(Res.string.trakt_watch_progress_subtitle),
    ),
)

@Composable
private fun continueWatchingOptions(): List<TrackingPickerOption<Int>> =
    ContinueWatchingDaysOptions.map { days ->
        val normalizedDays = normalizeContinueWatchingDaysCap(days)
        TrackingPickerOption(
            value = normalizedDays,
            title = continueWatchingDaysCapLabel(normalizedDays),
        )
    }

@Composable
private fun librarySourceModeLabel(source: LibrarySourceMode): String =
    stringResource(Res.string.trakt_library_source_nuvio)

@Composable
private fun watchProgressSourceLabel(source: WatchProgressSource): String =
    stringResource(Res.string.trakt_watch_progress_source_nuvio)

@Composable
private fun continueWatchingDaysCapLabel(daysCap: Int): String {
    val normalized = normalizeContinueWatchingDaysCap(daysCap)
    return if (normalized == CONTINUE_WATCHING_DAYS_CAP_ALL) {
        stringResource(Res.string.trakt_all_history)
    } else {
        stringResource(Res.string.trakt_days_format, normalized)
    }
}
