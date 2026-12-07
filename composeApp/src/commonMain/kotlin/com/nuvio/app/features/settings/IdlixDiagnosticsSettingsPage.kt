package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.idlix.IdlixApi
import com.nuvio.app.features.idlix.IdlixHttpException
import com.nuvio.app.features.idlix.IdlixPlaybackRegistry
import com.nuvio.app.features.idlix.IdlixRepository
import com.nuvio.app.features.idlix.extractIdlixMetaPreviews
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_copied
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_copy_all
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_empty
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_fetch_all
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_fetch_all_done
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_fetch_home
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_fetch_movie_detail
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_fetch_series_detail
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_fetch_trending
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_intro
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_loading
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_no_sample
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_sample_hint
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_test_stream
import nuvio.composeapp.generated.resources.settings_idlix_diagnostics_title
import org.jetbrains.compose.resources.stringResource

/**
 * Alat tangkap respons mentah IDLIX, khusus build uji.
 *
 * Tidak ada panggilan jaringan otomatis: API hanya dipanggil saat tombol
 * ditekan. Respons ditampilkan mentah apa adanya (body persis dari
 * IdlixApi, termasuk body error HTTP) supaya bisa disalin utuh dan
 * dibagikan sebagai bukti bentuk JSON asli dari jaringan pengguna.
 * Tombol detail memakai judul contoh pertama yang ditemukan extractor
 * pada respons Homepage atau Trending yang ditangkap di halaman ini,
 * jadi tidak ada slug contoh yang dikarang.
 */
internal fun LazyListScope.idlixDiagnosticsContent(
    isTablet: Boolean,
) {
    item {
        val tokens = MaterialTheme.nuvio
        val scope = rememberCoroutineScope()
        val clipboardManager = LocalClipboardManager.current
        val api = remember { IdlixApi() }

        var isLoading by remember { mutableStateOf(false) }
        var statusText by remember { mutableStateOf<String?>(null) }
        var bodyText by remember { mutableStateOf("") }
        var copied by remember { mutableStateOf(false) }
        var sampleMovieKey by remember { mutableStateOf<String?>(null) }
        var sampleSeriesKey by remember { mutableStateOf<String?>(null) }

        fun updateSamples(body: String) {
            val parsed = api.parseJsonObject(body) ?: return
            val previews = extractIdlixMetaPreviews(parsed, maxItems = 120)
            if (sampleMovieKey == null) {
                sampleMovieKey = previews.firstOrNull { it.type == "movie" }?.id
            }
            if (sampleSeriesKey == null) {
                sampleSeriesKey = previews.firstOrNull { it.type == "series" }?.id
            }
        }

        fun fetch(endpoint: String, updateSampleKeys: Boolean) {
            if (isLoading) return
            isLoading = true
            copied = false
            statusText = null
            scope.launch {
                try {
                    val response = api.request(endpoint)
                    bodyText = response.body
                    statusText = "GET $endpoint → HTTP ${response.status} • " +
                        "${response.body.encodeToByteArray().size} byte"
                    if (updateSampleKeys) updateSamples(response.body)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: IdlixHttpException) {
                    bodyText = error.body
                    statusText = "GET $endpoint → HTTP ${error.status} • " +
                        "${error.body.encodeToByteArray().size} byte"
                    if (updateSampleKeys) updateSamples(error.body)
                } catch (error: Throwable) {
                    bodyText = ""
                    statusText = "GET $endpoint → gagal: ${error.message ?: error.toString()}"
                } finally {
                    isLoading = false
                }
            }
        }

        val fetchAllDoneText = stringResource(Res.string.settings_idlix_diagnostics_fetch_all_done)
        val noSampleText = stringResource(Res.string.settings_idlix_diagnostics_no_sample)

        suspend fun fetchSection(label: String, endpoint: String, updateSampleKeys: Boolean): String {
            val header = "===== $label ====="
            return try {
                val response = api.request(endpoint)
                if (updateSampleKeys) updateSamples(response.body)
                "$header\nGET $endpoint → HTTP ${response.status} • " +
                    "${response.body.encodeToByteArray().size} byte\n\n${response.body}"
            } catch (error: CancellationException) {
                throw error
            } catch (error: IdlixHttpException) {
                if (updateSampleKeys) updateSamples(error.body)
                "$header\nGET $endpoint → HTTP ${error.status} • " +
                    "${error.body.encodeToByteArray().size} byte\n\n${error.body}"
            } catch (error: Throwable) {
                "$header\nGET $endpoint → gagal: ${error.message ?: error.toString()}"
            }
        }

        // Satu klik menangkap keempat endpoint sekaligus dan menampilkan
        // gabungannya, supaya tombol Salin Semua menyalin semuanya sekali jalan.
        fun fetchAll() {
            if (isLoading) return
            isLoading = true
            copied = false
            statusText = null
            scope.launch {
                try {
                    val sections = mutableListOf<String>()
                    sections += fetchSection("getHome", "/homepage", updateSampleKeys = true)
                    sections += fetchSection("getTrending", "/search/trending", updateSampleKeys = true)
                    val movieKey = sampleMovieKey
                    sections += if (movieKey != null) {
                        fetchSection(
                            "getMovieDetail",
                            "/movies/${IdlixApi.encodePathSegment(movieKey)}",
                            updateSampleKeys = false,
                        )
                    } else {
                        "===== getMovieDetail =====\n$noSampleText"
                    }
                    val seriesKey = sampleSeriesKey
                    sections += if (seriesKey != null) {
                        fetchSection(
                            "getSeriesDetail",
                            "/series/${IdlixApi.encodePathSegment(seriesKey)}",
                            updateSampleKeys = false,
                        )
                    } else {
                        "===== getSeriesDetail =====\n$noSampleText"
                    }
                    bodyText = sections.joinToString(separator = "\n\n")
                    statusText = "$fetchAllDoneText • 4 endpoint • " +
                        "${bodyText.encodeToByteArray().size} byte"
                } finally {
                    isLoading = false
                }
            }
        }

        // Uji rantai putar film contoh: slug contoh dipetakan ke UUID
        // konten lewat registry, atau lewat detail film bila registry
        // belum punya petanya, lalu traceStream menjalankan rantainya.
        fun testStreamChain() {
            if (isLoading) return
            val slug = sampleMovieKey ?: return
            isLoading = true
            copied = false
            statusText = null
            scope.launch {
                try {
                    val detailSteps = IdlixRepository.traceDetailSample(slug)
                    val contentId = IdlixPlaybackRegistry.contentIdFor(slug)
                        ?: IdlixRepository.getMovieDetail(slug)?.id
                        ?: slug
                    val steps = IdlixRepository.traceStream("movie", contentId, "")
                    bodyText = (listOf(
                        "===== Uji Rantai Putar =====\n" +
                            "movie: $slug -> contentId: $contentId",
                    ) + detailSteps + steps).joinToString(separator = "\n")
                    statusText = if (steps.lastOrNull()?.startsWith("GAGAL:") == true) {
                        "Uji rantai putar GAGAL - ${steps.size} tahap"
                    } else {
                        "Uji rantai putar selesai - ${steps.size} tahap"
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    bodyText = ""
                    statusText = "Uji rantai putar gagal: ${error.message ?: error.toString()}"
                } finally {
                    isLoading = false
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(Res.string.settings_idlix_diagnostics_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
            )

            Button(
                onClick = { fetchAll() },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.settings_idlix_diagnostics_fetch_all))
            }
            Button(
                onClick = { testStreamChain() },
                enabled = !isLoading && sampleMovieKey != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.settings_idlix_diagnostics_test_stream))
            }
            Button(
                onClick = { fetch("/homepage", updateSampleKeys = true) },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.settings_idlix_diagnostics_fetch_home))
            }
            Button(
                onClick = { fetch("/search/trending", updateSampleKeys = true) },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.settings_idlix_diagnostics_fetch_trending))
            }
            Button(
                onClick = {
                    val key = sampleMovieKey ?: return@Button
                    fetch(
                        endpoint = "/movies/${IdlixApi.encodePathSegment(key)}",
                        updateSampleKeys = false,
                    )
                },
                enabled = !isLoading && sampleMovieKey != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.settings_idlix_diagnostics_fetch_movie_detail))
            }
            Button(
                onClick = {
                    val key = sampleSeriesKey ?: return@Button
                    fetch(
                        endpoint = "/series/${IdlixApi.encodePathSegment(key)}",
                        updateSampleKeys = false,
                    )
                },
                enabled = !isLoading && sampleSeriesKey != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(Res.string.settings_idlix_diagnostics_fetch_series_detail))
            }

            if (sampleMovieKey == null && sampleSeriesKey == null) {
                Text(
                    text = stringResource(Res.string.settings_idlix_diagnostics_sample_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            } else {
                Text(
                    text = listOfNotNull(
                        sampleMovieKey?.let { "movie: $it" },
                        sampleSeriesKey?.let { "series: $it" },
                    ).joinToString(separator = "\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            }

            if (isLoading) {
                Text(
                    text = stringResource(Res.string.settings_idlix_diagnostics_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textMuted,
                )
            }

            statusText?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textPrimary,
                )
            }

            SettingsGroup(isTablet = isTablet) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                ) {
                    if (bodyText.isBlank()) {
                        Text(
                            text = stringResource(Res.string.settings_idlix_diagnostics_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.colors.textMuted,
                        )
                    } else {
                        SelectionContainer {
                            Text(
                                text = bodyText,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = tokens.colors.textPrimary,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    clipboardManager.setText(AnnotatedString(bodyText))
                    copied = true
                },
                enabled = bodyText.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (copied) {
                        stringResource(Res.string.settings_idlix_diagnostics_copied)
                    } else {
                        stringResource(Res.string.settings_idlix_diagnostics_copy_all)
                    },
                )
            }

            Text(
                text = stringResource(Res.string.settings_idlix_diagnostics_title),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.colors.textMuted,
            )
        }
    }
}
