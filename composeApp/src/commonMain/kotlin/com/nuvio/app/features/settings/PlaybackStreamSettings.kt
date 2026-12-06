package com.nuvio.app.features.settings

import com.nuvio.app.core.ui.Slider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.nuvio.app.isIos
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.SOURCE_FALLBACK_MAX_SOURCES_RANGE
import com.nuvio.app.features.player.SOURCE_STARTUP_TIMEOUT_SECONDS_RANGE
import com.nuvio.app.features.player.SOURCE_STARTUP_TIMEOUT_SECONDS_STEP
import com.nuvio.app.features.player.STREAM_AUTO_PLAY_TIMEOUT_VALUES
import com.nuvio.app.features.streams.StreamAutoPlayMode
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import com.nuvio.app.features.player.PlayerSettingsUiState

@Composable
internal fun PlaybackStreamSettings(
    isTablet: Boolean,
    settings: PlayerSettingsUiState,
) {
    var showAutoPlayModeDialog by remember { mutableStateOf(false) }
    var showAutoPlayRegexDialog by remember { mutableStateOf(false) }
    val hapticFeedback = LocalHapticFeedback.current
    Column(verticalArrangement = Arrangement.spacedBy(if (isTablet) 18.dp else 12.dp)) {
        SettingsSection(
            title = stringResource(Res.string.settings_playback_section_stream_auto_play),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_playback_stream_selection_mode),
                    description = stringResource(settings.streamAutoPlayMode.labelRes),
                    isTablet = isTablet,
                    onClick = { showAutoPlayModeDialog = true },
                )
                if (settings.streamAutoPlayMode == StreamAutoPlayMode.REGEX_MATCH) {
                    SettingsGroupDivider(isTablet = isTablet)
                    val notSetLabel = stringResource(Res.string.settings_playback_not_set)
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_playback_regex_pattern),
                        description = settings.streamAutoPlayRegex.ifBlank { notSetLabel },
                        isTablet = isTablet,
                        onClick = { showAutoPlayRegexDialog = true },
                    )
                }
                if (settings.streamAutoPlayMode != StreamAutoPlayMode.MANUAL) {
                    // Excludes the engine switch on error (Android only): both react to the same failure.
                    // Only the switch that is off is locked, so both stay reachable if both ended up on.
                    val blockedByEngineSwitch = !isIos && settings.autoSwitchPlaybackEngineOnError &&
                        !settings.streamAutoPlayFallbackOnFailure
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsSwitchRow(
                        title = stringResource(Res.string.settings_playback_fallback_next_source),
                        description = stringResource(
                            if (blockedByEngineSwitch) {
                                Res.string.settings_playback_fallback_next_source_blocked_by_engine_switch
                            } else {
                                Res.string.settings_playback_fallback_next_source_description
                            },
                        ),
                        checked = settings.streamAutoPlayFallbackOnFailure,
                        enabled = !settings.externalPlayerEnabled && !blockedByEngineSwitch,
                        isTablet = isTablet,
                        onCheckedChange = PlayerSettingsRepository::setStreamAutoPlayFallbackOnFailure,
                    )
                    if (settings.streamAutoPlayFallbackOnFailure && !blockedByEngineSwitch) {
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsSliderRow(
                            title = stringResource(Res.string.settings_playback_fallback_max_sources),
                            value = settings.streamAutoPlayFallbackMaxSources,
                            valueText = { count -> count.toString() },
                            valueRange = SOURCE_FALLBACK_MAX_SOURCES_RANGE,
                            step = 1,
                            isTablet = isTablet,
                            enabled = !settings.externalPlayerEnabled,
                            onValueChange = PlayerSettingsRepository::setStreamAutoPlayFallbackMaxSources,
                        )
                        SettingsGroupDivider(isTablet = isTablet)
                        SettingsSliderRow(
                            title = stringResource(Res.string.settings_playback_fallback_startup_timeout),
                            value = settings.streamAutoPlayFallbackStartupTimeoutSeconds,
                            valueText = { seconds -> stringResource(Res.string.settings_playback_timeout_seconds, seconds) },
                            valueRange = SOURCE_STARTUP_TIMEOUT_SECONDS_RANGE,
                            step = SOURCE_STARTUP_TIMEOUT_SECONDS_STEP,
                            isTablet = isTablet,
                            enabled = !settings.externalPlayerEnabled,
                            onValueChange = PlayerSettingsRepository::setStreamAutoPlayFallbackStartupTimeoutSeconds,
                        )
                    }
                }
                SettingsGroupDivider(isTablet = isTablet)
                val timeoutSec = settings.streamAutoPlayTimeoutSeconds
                val timeoutLabel = when (timeoutSec) {
                    0 -> stringResource(Res.string.settings_playback_timeout_instant)
                    Int.MAX_VALUE -> stringResource(Res.string.settings_playback_timeout_unlimited)
                    else -> stringResource(Res.string.settings_playback_timeout_seconds, timeoutSec)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (isTablet) 18.dp else 16.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = stringResource(Res.string.settings_playback_stream_timeout),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(Res.string.settings_playback_stream_timeout_description),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        ValueBox(text = timeoutLabel, modifier = Modifier.wrapContentWidth())
                    }
                    val timeoutIndex = STREAM_AUTO_PLAY_TIMEOUT_VALUES.indexOf(timeoutSec)
                        .coerceAtLeast(0)
                    val maxIndex = (STREAM_AUTO_PLAY_TIMEOUT_VALUES.size - 1).toFloat()
                    var sliderValue by remember(timeoutIndex) { mutableFloatStateOf(timeoutIndex.toFloat()) }
                    var lastHapticStep by remember(timeoutIndex) { mutableStateOf(timeoutIndex.toFloat()) }
                    Slider(
                        value = sliderValue,
                        onValueChange = {
                            val snapped = snapToStep(it, 1f)
                            sliderValue = snapped

                            if (snapped != lastHapticStep) {
                                lastHapticStep = snapped
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        },
                        onValueChangeFinished = {
                            val index = sliderValue.toInt().coerceIn(0, STREAM_AUTO_PLAY_TIMEOUT_VALUES.size - 1)
                            PlayerSettingsRepository.setStreamAutoPlayTimeoutSeconds(STREAM_AUTO_PLAY_TIMEOUT_VALUES[index])
                        },
                        valueRange = 0f..maxIndex,
                        steps = calculateSteps(0f, maxIndex, 1f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showAutoPlayModeDialog) {
        StreamAutoPlayModeDialog(
            selectedMode = settings.streamAutoPlayMode,
            onModeSelected = {
                PlayerSettingsRepository.setStreamAutoPlayMode(it)
                showAutoPlayModeDialog = false
            },
            onDismiss = { showAutoPlayModeDialog = false },
        )
    }

    if (showAutoPlayRegexDialog) {
        StreamAutoPlayRegexDialog(
            initialRegex = settings.streamAutoPlayRegex,
            onSave = {
                PlayerSettingsRepository.setStreamAutoPlayRegex(it)
                showAutoPlayRegexDialog = false
            },
            onDismiss = { showAutoPlayRegexDialog = false },
        )
    }
}

internal val StreamAutoPlayMode.labelRes: StringResource
    get() = when (this) {
        StreamAutoPlayMode.MANUAL -> Res.string.settings_playback_stream_selection_mode_manual
        StreamAutoPlayMode.FIRST_STREAM -> Res.string.settings_playback_stream_selection_mode_first_stream
        StreamAutoPlayMode.REGEX_MATCH -> Res.string.settings_playback_stream_selection_mode_regex
    }
