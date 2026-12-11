package io.github.beal1031.fin2go.ui.downloads

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.beal1031.fin2go.data.download.ActiveDownload
import io.github.beal1031.fin2go.data.download.Download
import io.github.beal1031.fin2go.data.download.DownloadRepository
import io.github.beal1031.fin2go.data.download.DownloadState
import io.github.beal1031.fin2go.data.media.OfflineLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemDto

/**
 * A movie on the page. [state] is [DownloadState.Downloaded], or how far it is while it still loads;
 * [sizeBytes] is only known when it is finished.
 */
data class DownloadedMovie(
    val id: String,
    val title: String,
    val sizeBytes: Long,
    val state: DownloadState = DownloadState.Downloaded,
)

/** An episode on the page, like [DownloadedMovie]. [number] is its number in the season, if known. */
data class DownloadedEpisode(
    val id: String,
    val number: Int?,
    val title: String,
    val sizeBytes: Long,
    val state: DownloadState = DownloadState.Downloaded,
)

/** The episodes of one season on the page, in order. [number] 0 are the specials. */
data class DownloadedSeason(val number: Int, val episodes: List<DownloadedEpisode>) {
    val episodeIds: List<String> get() = episodes.map { it.id }
    val sizeBytes: Long get() = episodes.sumOf { it.sizeBytes }
    val state: DownloadState get() = combined(episodes.map { it.state })
}

/** A series with at least one downloaded or loading episode, with its seasons in order. */
data class DownloadedSeries(val id: String, val title: String, val seasons: List<DownloadedSeason>) {
    val episodeIds: List<String> get() = seasons.flatMap { it.episodeIds }
    val sizeBytes: Long get() = seasons.sumOf { it.sizeBytes }
    val state: DownloadState get() = combined(seasons.flatMap { season -> season.episodes.map { it.state } })
}

/**
 * What the user is asked about before it goes. [itemIds] are the movies and episodes that are deleted,
 * or cancelled when they still load.
 */
sealed interface DeleteRequest {
    val itemIds: List<String>

    data class Movie(val movie: DownloadedMovie) : DeleteRequest {
        override val itemIds get() = listOf(movie.id)
    }

    data class Series(val series: DownloadedSeries) : DeleteRequest {
        override val itemIds get() = series.episodeIds
    }

    data class Season(val series: DownloadedSeries, val season: DownloadedSeason) : DeleteRequest {
        override val itemIds get() = season.episodeIds
    }

    data class Episode(val episode: DownloadedEpisode) : DeleteRequest {
        override val itemIds get() = listOf(episode.id)
    }

    data class All(override val itemIds: List<String>, val sizeBytes: Long) : DeleteRequest
}

/**
 * Everything the page shows. [expandedSeries] are the series whose seasons are shown, [expandedSeasons]
 * the seasons whose episodes are shown (see [seasonKey]); [confirming] is the question shown before deleting, or null.
 */
data class DownloadsState(
    val loading: Boolean = true,
    val movies: List<DownloadedMovie> = emptyList(),
    val series: List<DownloadedSeries> = emptyList(),
    val expandedSeries: Set<String> = emptySet(),
    val expandedSeasons: Set<String> = emptySet(),
    val confirming: DeleteRequest? = null,
) {
    val isEmpty: Boolean get() = movies.isEmpty() && series.isEmpty()

    /** Everything on the page, for "Delete all downloads". */
    val all: DeleteRequest.All
        get() = DeleteRequest.All(
            itemIds = movies.map { it.id } + series.flatMap { it.episodeIds },
            sizeBytes = movies.sumOf { it.sizeBytes } + series.sumOf { it.sizeBytes },
        )
}

/**
 * Lists the downloads, finished or still loading, grouped into movies and series with their seasons and episodes,
 * and deletes them. A download that still loads is cancelled instead.
 */
class DownloadsViewModel(application: Application) : AndroidViewModel(application) {
    private val downloads = DownloadRepository(application)
    private val offline = OfflineLibrary(application)

    private val _state = MutableStateFlow(DownloadsState())
    val state: StateFlow<DownloadsState> = _state.asStateFlow()

    /** The ids of the downloads that still load, to cancel them instead of deleting. */
    private var activeIds = emptySet<String>()

    init {
        // The saved info is read only when a download is finished or deleted; the progress changes every second.
        val finished = downloads.downloads.map(::readInfo).flowOn(Dispatchers.IO)
        viewModelScope.launch {
            combine(finished, downloads.active) { info, active -> group(info, active) }.collect { (movies, series) ->
                _state.update { it.copy(loading = false, movies = movies, series = series) }
            }
        }
    }

    /** Shows or hides the seasons of a series. */
    fun toggleSeries(seriesId: String) = _state.update {
        val expanded = if (seriesId in it.expandedSeries) it.expandedSeries - seriesId else it.expandedSeries + seriesId
        it.copy(expandedSeries = expanded)
    }

    /** Shows or hides the episodes of a season. */
    fun toggleSeason(seriesId: String, season: Int) = _state.update {
        val key = seasonKey(seriesId, season)
        val expanded = if (key in it.expandedSeasons) it.expandedSeasons - key else it.expandedSeasons + key
        it.copy(expandedSeasons = expanded)
    }

    fun askDelete(request: DeleteRequest) = _state.update { it.copy(confirming = request) }

    fun dismissDelete() = _state.update { it.copy(confirming = null) }

    /** Deletes what the question was about, one after the other; what still loads is cancelled. */
    fun confirmDelete() {
        val request = _state.value.confirming ?: return
        _state.update { it.copy(confirming = null) }
        val loading = activeIds
        viewModelScope.launch {
            request.itemIds.forEach { if (it in loading) downloads.cancel(it) else downloads.delete(it) }
        }
    }

    /** The finished downloads with what was saved about them, so this also works offline. */
    private suspend fun readInfo(all: Map<String, Download>): FinishedInfo = FinishedInfo(
        downloads = all,
        items = offline.items().associateBy { it.id.toString() },
        seriesNames = offline.series().associate { it.id.toString() to it.name.orEmpty() },
    )

    /** Puts finished and loading downloads together into movies and series, each sorted by name. */
    private fun group(info: FinishedInfo, active: List<ActiveDownload>): Pair<List<DownloadedMovie>, List<DownloadedSeries>> {
        val loading = active.filter { it.itemId !in info.downloads }
        activeIds = loading.map { it.itemId }.toSet()

        val (finishedEpisodes, finishedMovies) = info.downloads.values.partition { it.seriesId != null }
        val movies = finishedMovies.map { DownloadedMovie(it.itemId, info.items[it.itemId]?.name.orEmpty(), it.sizeBytes) } +
            loading.filter { it.label.seriesId == null }.map { DownloadedMovie(it.itemId, it.label.title, 0L, it.state) }

        val episodes = finishedEpisodes.map {
            val item = info.items[it.itemId]
            val seriesId = checkNotNull(it.seriesId)
            EpisodeInSeries(
                seriesId = seriesId,
                seriesTitle = info.seriesNames[seriesId] ?: item?.seriesName,
                season = item?.parentIndexNumber ?: 1,
                episode = DownloadedEpisode(it.itemId, item?.indexNumber, item?.name.orEmpty(), it.sizeBytes),
            )
        } + loading.mapNotNull {
            val seriesId = it.label.seriesId ?: return@mapNotNull null
            EpisodeInSeries(
                seriesId = seriesId,
                seriesTitle = info.seriesNames[seriesId] ?: it.label.seriesTitle,
                season = it.label.season ?: 1,
                episode = DownloadedEpisode(it.itemId, it.label.episode, it.label.title, 0L, it.state),
            )
        }

        val series = episodes.groupBy { it.seriesId }.map { (seriesId, seriesEpisodes) ->
            val seasons = seriesEpisodes
                .groupBy { it.season }
                .toSortedMap()
                .map { (number, seasonEpisodes) ->
                    DownloadedSeason(number, seasonEpisodes.map { it.episode }.sortedBy { it.number ?: Int.MAX_VALUE })
                }
            DownloadedSeries(seriesId, seriesEpisodes.firstNotNullOfOrNull { it.seriesTitle }.orEmpty(), seasons)
        }

        return movies.sortedBy { it.title.lowercase() } to series.sortedBy { it.title.lowercase() }
    }

    private class FinishedInfo(
        val downloads: Map<String, Download>,
        val items: Map<String, BaseItemDto>,
        val seriesNames: Map<String, String>,
    )

    private class EpisodeInSeries(
        val seriesId: String,
        val seriesTitle: String?,
        val season: Int,
        val episode: DownloadedEpisode,
    )
}

/** Identifies a season in [DownloadsState.expandedSeasons]; also used as its key in the list. */
fun seasonKey(seriesId: String, season: Int) = "$seriesId/$season"

/**
 * How far a group of downloads is together: finished when all are, else the share loaded so far,
 * counting finished ones as whole and waiting ones as nothing.
 */
private fun combined(states: List<DownloadState>): DownloadState {
    if (states.all { it == DownloadState.Downloaded }) return DownloadState.Downloaded
    if (states.none { it is DownloadState.Downloading }) return DownloadState.Waiting
    val loaded = states.sumOf {
        when (it) {
            DownloadState.Downloaded -> 1.0
            is DownloadState.Downloading -> (it.progress ?: 0f).toDouble()
            else -> 0.0
        }
    }
    return DownloadState.Downloading((loaded / states.size).toFloat())
}
