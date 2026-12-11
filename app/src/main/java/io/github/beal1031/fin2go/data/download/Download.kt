package io.github.beal1031.fin2go.data.download

import kotlinx.serialization.Serializable

/**
 * A movie or episode that is completely downloaded. The folder of the download also holds `item.json`
 * (everything the server knows about the item) and its pictures, for showing it without internet later.
 */
@Serializable
data class Download(
    val itemId: String,
    /** The account it was downloaded with. */
    val serverId: String,
    val userId: String,
    /** Only set for episodes. */
    val seriesId: String? = null,
    val seasonId: String? = null,
    /** Name of the video file inside the folder, e.g. "video.mkv". */
    val fileName: String,
    val sizeBytes: Long,
)

/** How far the download of one movie or episode is. */
sealed interface DownloadState {
    data object NotDownloaded : DownloadState

    /** Waiting to start, e.g. for Wi-Fi. */
    data object Waiting : DownloadState

    /** [progress] from 0 to 1; null when the server does not say how big the file is. */
    data class Downloading(val progress: Float?) : DownloadState

    data object Downloaded : DownloadState
}

/**
 * What the page "Manage downloads" needs to show a download before it is finished:
 * its title and, for an episode, where it belongs.
 */
data class DownloadLabel(
    val title: String,
    val seriesId: String? = null,
    val seriesTitle: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** Size of the video file, if the server said it. */
    val sizeBytes: Long? = null,
)

/** A download that is waiting or running. [state] is [DownloadState.Waiting] or [DownloadState.Downloading]. */
data class ActiveDownload(val itemId: String, val label: DownloadLabel, val state: DownloadState) {
    /** What it still needs on the phone; 0 when the size is unknown. */
    val remainingBytes: Long
        get() {
            val size = label.sizeBytes ?: return 0L
            val loaded = (state as? DownloadState.Downloading)?.progress ?: 0f
            return (size * (1f - loaded)).toLong()
        }
}

/**
 * How much space the downloads take on the phone, how much is still free there,
 * and how much the waiting and running downloads still need ([pendingBytes], as far as their size is known).
 */
data class StorageUsage(val usedBytes: Long, val freeBytes: Long, val pendingBytes: Long = 0L)
