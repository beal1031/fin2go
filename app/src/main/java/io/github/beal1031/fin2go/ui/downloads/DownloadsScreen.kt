package io.github.beal1031.fin2go.ui.downloads

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.beal1031.fin2go.R
import io.github.beal1031.fin2go.data.download.DownloadState
import io.github.beal1031.fin2go.ui.PREVIEW_PHONE
import io.github.beal1031.fin2go.ui.PreviewImage
import io.github.beal1031.fin2go.ui.WithPreviewImages
import io.github.beal1031.fin2go.ui.components.AppTopBar
import io.github.beal1031.fin2go.ui.components.CenteredBox
import io.github.beal1031.fin2go.ui.settings.SectionTitle
import io.github.beal1031.fin2go.ui.settings.transparentRow
import io.github.beal1031.fin2go.ui.theme.Fin2goTheme

/** Connects the ViewModel to the UI. Used by the app. */
@Composable
fun DownloadsScreen(modifier: Modifier = Modifier, viewModel: DownloadsViewModel = viewModel()) {
    val state by viewModel.state.collectAsState()
    DownloadsContent(
        state = state,
        onToggleSeries = viewModel::toggleSeries,
        onToggleSeason = viewModel::toggleSeason,
        onAskDelete = viewModel::askDelete,
        onDismissDelete = viewModel::dismissDelete,
        onConfirmDelete = viewModel::confirmDelete,
        modifier = modifier,
    )
}

/**
 * The pure UI: first the downloads still waiting or running, with their progress live; then the downloaded movies
 * and the series. A tap on a series shows its seasons,
 * a tap on a season its episodes. Every movie, series, season and episode has a bin; at the end everything can be deleted at once.
 * Each delete is asked first. The top bar is above it, in AppNavigation.
 */
@Composable
fun DownloadsContent(
    state: DownloadsState,
    onToggleSeries: (String) -> Unit,
    onToggleSeason: (seriesId: String, season: Int) -> Unit,
    onAskDelete: (DeleteRequest) -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        when {
            state.loading -> CenteredBox { CircularProgressIndicator() }

            state.isEmpty -> CenteredBox {
                Text(stringResource(R.string.downloads_empty), textAlign = TextAlign.Center)
            }

            // The list is at most 400dp wide and centered.
            else -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    if (state.movies.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.movies)) }
                        items(state.movies, key = { it.id }) { movie ->
                            DownloadRow(
                                title = movie.title,
                                text = sizeOrStatus(movie.sizeBytes, movie.state),
                                state = movie.state,
                                onDelete = { onAskDelete(DeleteRequest.Movie(movie)) },
                            )
                        }
                    }
                    if (state.series.isNotEmpty()) {
                        item { SectionTitle(stringResource(R.string.series)) }
                        state.series.forEach { series ->
                            val expanded = series.id in state.expandedSeries
                            item(key = series.id) {
                                DownloadRow(
                                    title = series.title,
                                    text = episodesAnd(series.episodeIds.size, sizeOrStatus(series.sizeBytes, series.state)),
                                    state = series.state,
                                    onDelete = { onAskDelete(DeleteRequest.Series(series)) },
                                    expanded = expanded,
                                    onClick = { onToggleSeries(series.id) },
                                )
                            }
                            if (expanded) {
                                series.seasons.forEach { season ->
                                    val key = seasonKey(series.id, season.number)
                                    val seasonExpanded = key in state.expandedSeasons
                                    item(key = key) {
                                        DownloadRow(
                                            title = seasonName(season.number),
                                            text = episodesAnd(season.episodeIds.size, sizeOrStatus(season.sizeBytes, season.state)),
                                            state = season.state,
                                            onDelete = { onAskDelete(DeleteRequest.Season(series, season)) },
                                            expanded = seasonExpanded,
                                            onClick = { onToggleSeason(series.id, season.number) },
                                            // Indented one step below the series.
                                            modifier = Modifier.padding(start = 40.dp),
                                        )
                                    }
                                    if (seasonExpanded) {
                                        items(season.episodes, key = { it.id }) { episode ->
                                            DownloadRow(
                                                title = episode.title,
                                                text = episodeAndSize(season.number, episode),
                                                state = episode.state,
                                                onDelete = { onAskDelete(DeleteRequest.Episode(episode)) },
                                                // Indented one more step below the season.
                                                modifier = Modifier.padding(start = 80.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
                            OutlinedButton(
                                onClick = { onAskDelete(state.all) },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Text(stringResource(R.string.downloads_delete_all))
                            }
                        }
                    }
                }
            }
        }
    }
    state.confirming?.let { DeleteDialog(request = it, onConfirm = onConfirmDelete, onDismiss = onDismissDelete) }
}

/**
 * One movie, series, season or episode: name, what it takes, and a bin at the end.
 * While it still loads ([state] is not [DownloadState.Downloaded]), a bar below shows how far, and the bin cancels.
 * With [onClick], the row can be tapped and shows an arrow that points down while [expanded].
 */
@Composable
private fun DownloadRow(
    title: String,
    text: String,
    state: DownloadState,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text)
                if (state is DownloadState.Downloading) {
                    val progress = state.progress
                    if (progress != null) {
                        // No dot at the end and no gap: just the bar.
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    } else {
                        // The server did not say how big the file is: a bar that runs back and forth.
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), gapSize = 0.dp)
                    }
                }
            }
        },
        leadingContent = if (onClick != null) {
            {
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.rotate(if (expanded) 90f else 0f),
                )
            }
        } else {
            null
        },
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = stringResource(
                        if (state == DownloadState.Downloaded) R.string.download_delete_confirm else R.string.download_cancel_confirm,
                    ),
                )
            }
        },
        colors = transparentRow(),
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    )
}

/** The question before deleting, with what goes and how much. */
@Composable
private fun DeleteDialog(request: DeleteRequest, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val title: String
    val text: String
    // A single movie or episode that still loads is cancelled, with the same question as on its page.
    val single = when (request) {
        is DeleteRequest.Movie -> request.movie.title to request.movie.state
        is DeleteRequest.Episode -> request.episode.title to request.episode.state
        else -> null
    }
    val cancel = single != null && single.second != DownloadState.Downloaded
    when (request) {
        is DeleteRequest.Movie, is DeleteRequest.Episode -> {
            title = stringResource(if (cancel) R.string.download_cancel_title else R.string.download_delete_title)
            text = if (cancel) {
                stringResource(R.string.download_cancel_text)
            } else {
                stringResource(R.string.download_delete_text, single?.first.orEmpty())
            }
        }
        is DeleteRequest.Series -> {
            title = stringResource(R.string.download_season_delete_title, request.series.title)
            text = episodesDeleted(request.itemIds.size)
        }
        is DeleteRequest.Season -> {
            val name = stringResource(R.string.downloads_series_season, request.series.title, seasonName(request.season.number))
            title = stringResource(R.string.download_season_delete_title, name)
            text = episodesDeleted(request.itemIds.size)
        }
        is DeleteRequest.All -> {
            title = stringResource(R.string.downloads_delete_all_title)
            text = stringResource(R.string.downloads_delete_all_text, fileSize(request.sizeBytes))
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(if (cancel) R.string.download_cancel_confirm else R.string.download_delete_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

/** "Season 2", or "Specials" for season 0. */
@Composable
private fun seasonName(number: Int): String =
    if (number == 0) stringResource(R.string.series_specials) else stringResource(R.string.series_season_number, number)

/** E.g. "3 episodes · 4.2 GB" or "3 episodes · Downloading, 42 %". */
@Composable
private fun episodesAnd(count: Int, sizeOrStatus: String): String =
    pluralStringResource(R.plurals.downloads_episodes_size, count, count, sizeOrStatus)

/** The size when finished, else how far it is, e.g. "Downloading, 42 %" or "Download waiting for Wi-Fi". */
@Composable
private fun sizeOrStatus(sizeBytes: Long, state: DownloadState): String = when (state) {
    DownloadState.Downloaded -> fileSize(sizeBytes)
    is DownloadState.Downloading -> state.progress?.let { stringResource(R.string.download_running, (it * 100).toInt()) }
        ?: stringResource(R.string.download_notification_text)
    else -> stringResource(R.string.download_waiting)
}

/** E.g. "S1:E3 · 1.2 GB" or "S1:E3 · Downloading, 42 %"; without the number when the episode has none. */
@Composable
private fun episodeAndSize(season: Int, episode: DownloadedEpisode): String {
    val size = sizeOrStatus(episode.sizeBytes, episode.state)
    val number = episode.number ?: return size
    return stringResource(R.string.downloads_episode_size, stringResource(R.string.episode_number, season, number), size)
}

/** E.g. "3 episodes will be removed from this phone." */
@Composable
private fun episodesDeleted(count: Int): String =
    pluralStringResource(R.plurals.download_season_delete_text, count, count)

/** A size as Android shows it, e.g. "4.2 GB". */
@Composable
private fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

// --- Previews: one per state of the page ---

private val sampleMovies = listOf(
    DownloadedMovie(id = "m1", title = "Big Buck Bunny", sizeBytes = 1_200_000_000),
    DownloadedMovie(id = "m2", title = "Sintel", sizeBytes = 2_400_000_000),
)

private val sampleCaminandes = DownloadedSeries(
    id = "s1",
    title = "Caminandes",
    seasons = listOf(
        DownloadedSeason(number = 0, episodes = listOf(DownloadedEpisode("sp1", 1, "Making of", 300_000_000))),
        DownloadedSeason(
            number = 1,
            episodes = listOf(
                DownloadedEpisode("e1", 1, "Llama Drama", 900_000_000),
                DownloadedEpisode("e2", 2, "Gran Dillama", 900_000_000),
            ),
        ),
        DownloadedSeason(
            number = 2,
            episodes = listOf(
                DownloadedEpisode("e3", 1, "Llamigos", 1_000_000_000),
                DownloadedEpisode("e4", 2, "Over the Fence", 1_100_000_000),
                DownloadedEpisode("e5", 3, "Winter Grass", 1_000_000_000),
            ),
        ),
    ),
)

private val sampleCosmos = DownloadedSeries(
    id = "s2",
    title = "Cosmos Laundromat",
    seasons = listOf(
        DownloadedSeason(number = 1, episodes = listOf(DownloadedEpisode("c1", 1, "First Cycle", 1_100_000_000))),
    ),
)

private val sampleState = DownloadsState(loading = false, movies = sampleMovies, series = listOf(sampleCaminandes, sampleCosmos))


@Composable
private fun DownloadsPreview(state: DownloadsState) {
    Fin2goTheme {
        WithPreviewImages {
            // Same Scaffold as in MainActivity, so status bar and camera cutout are respected.
            Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                // In the app the top bar comes from AppNavigation; here it is added so it looks the same.
                Column(modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)) {
                    AppTopBar(
                        userName = "sen",
                        profileImageUrl = PreviewImage.PROFILE.url,
                        onOpenSettings = {},
                        onSignOut = {},
                        title = stringResource(R.string.settings_manage_downloads),
                        onBack = {},
                    )
                    DownloadsContent(
                        state = state,
                        onToggleSeries = {},
                        onToggleSeason = { _, _ -> },
                        onAskDelete = {},
                        onDismissDelete = {},
                        onConfirmDelete = {},
                    )
                }
            }
        }
    }
}

@Preview(name = "1 Loading", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun DownloadsLoadingPreview() = DownloadsPreview(DownloadsState())

@Preview(name = "2 Movies and series", showSystemUi = true, device = PREVIEW_PHONE)
@Preview(name = "2b German", showSystemUi = true, device = PREVIEW_PHONE, locale = "de")
@Preview(name = "2c French", showSystemUi = true, device = PREVIEW_PHONE, locale = "fr")
@Preview(name = "2d Luxembourgish", showSystemUi = true, device = PREVIEW_PHONE, locale = "lb")
@Composable
private fun DownloadsListPreview() = DownloadsPreview(sampleState)

/** A movie that loads, one without known size, and a season with one episode loading and one waiting. */
private val sampleLoading = sampleState.copy(
    movies = sampleMovies + listOf(
        DownloadedMovie(id = "m3", title = "Spring", sizeBytes = 0, state = DownloadState.Downloading(0.42f)),
        DownloadedMovie(id = "m4", title = "Tears of Steel", sizeBytes = 0, state = DownloadState.Downloading(null)),
    ),
    series = listOf(
        sampleCaminandes.copy(
            seasons = sampleCaminandes.seasons + DownloadedSeason(
                number = 3,
                episodes = listOf(
                    DownloadedEpisode("e6", 1, "Snow Day", 0, DownloadState.Downloading(0.6f)),
                    DownloadedEpisode("e7", 2, "Thaw", 0, DownloadState.Waiting),
                ),
            ),
        ),
        sampleCosmos,
    ),
    expandedSeries = setOf("s1"),
    expandedSeasons = setOf(seasonKey("s1", 3)),
)

@Preview(name = "2e Downloads still loading, in the list", showSystemUi = true, device = PREVIEW_PHONE)
@Preview(name = "2f German", showSystemUi = true, device = PREVIEW_PHONE, locale = "de")
@Composable
private fun DownloadsLoadingItemsPreview() = DownloadsPreview(sampleLoading)

@Preview(name = "7f Question: cancel a loading episode", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun DownloadsCancelEpisodePreview() = DownloadsPreview(
    sampleLoading.copy(confirming = DeleteRequest.Episode(sampleLoading.series[0].seasons[3].episodes[0])),
)

@Preview(name = "3 Series opened: its seasons", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun DownloadsExpandedPreview() = DownloadsPreview(sampleState.copy(expandedSeries = setOf("s1")))

@Preview(name = "3b Season opened: its episodes", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun DownloadsEpisodesPreview() = DownloadsPreview(
    sampleState.copy(expandedSeries = setOf("s1"), expandedSeasons = setOf(seasonKey("s1", 2))),
)

@Preview(name = "4 No downloads", showSystemUi = true, device = PREVIEW_PHONE)
@Preview(name = "4b German", showSystemUi = true, device = PREVIEW_PHONE, locale = "de")
@Composable
private fun DownloadsEmptyPreview() = DownloadsPreview(DownloadsState(loading = false))

@Preview(name = "5 Question: delete movie", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun DownloadsDeleteMoviePreview() =
    DownloadsPreview(sampleState.copy(confirming = DeleteRequest.Movie(sampleMovies[1])))

@Preview(name = "6 Question: delete series", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun DownloadsDeleteSeriesPreview() =
    DownloadsPreview(sampleState.copy(confirming = DeleteRequest.Series(sampleCaminandes)))

@Preview(name = "7 Question: delete season", showSystemUi = true, device = PREVIEW_PHONE)
@Preview(name = "7b German", showSystemUi = true, device = PREVIEW_PHONE, locale = "de")
@Preview(name = "7c French", showSystemUi = true, device = PREVIEW_PHONE, locale = "fr")
@Preview(name = "7d Luxembourgish", showSystemUi = true, device = PREVIEW_PHONE, locale = "lb")
@Composable
private fun DownloadsDeleteSeasonPreview() = DownloadsPreview(
    sampleState.copy(
        expandedSeries = setOf("s1"),
        confirming = DeleteRequest.Season(sampleCaminandes, sampleCaminandes.seasons[2]),
    ),
)

@Preview(name = "7e Question: delete episode", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun DownloadsDeleteEpisodePreview() = DownloadsPreview(
    sampleState.copy(
        expandedSeries = setOf("s1"),
        expandedSeasons = setOf(seasonKey("s1", 2)),
        confirming = DeleteRequest.Episode(sampleCaminandes.seasons[2].episodes[1]),
    ),
)

@Preview(name = "8 Question: delete everything", showSystemUi = true, device = PREVIEW_PHONE)
@Preview(name = "8b German", showSystemUi = true, device = PREVIEW_PHONE, locale = "de")
@Preview(name = "8c French", showSystemUi = true, device = PREVIEW_PHONE, locale = "fr")
@Preview(name = "8d Luxembourgish", showSystemUi = true, device = PREVIEW_PHONE, locale = "lb")
@Composable
private fun DownloadsDeleteAllPreview() = DownloadsPreview(sampleState.copy(confirming = sampleState.all))
