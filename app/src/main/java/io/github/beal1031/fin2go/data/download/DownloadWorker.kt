package io.github.beal1031.fin2go.data.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.system.ErrnoException
import android.system.OsConstants
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.beal1031.fin2go.OpenRequest
import io.github.beal1031.fin2go.R
import io.github.beal1031.fin2go.data.JellyfinClient
import io.github.beal1031.fin2go.data.account.AccountStore
import io.github.beal1031.fin2go.data.playback.PlaybackRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.model.api.BaseItemKind
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Downloads one movie or episode in its original quality: first what the server knows about it
 * and its pictures, then the video file. While it runs, a notification shows the progress.
 * When the connection drops, it is tried again later and continues where it stopped.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val downloads = DownloadRepository(context)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val itemId = inputData.getString(ITEM_ID) ?: return@withContext Result.failure()
        // The app may have been closed: then the API client does not know the server yet.
        val account = AccountStore(applicationContext).account.first() ?: return@withContext Result.failure()
        val api = JellyfinClient.api(applicationContext)
        api.update(baseUrl = account.serverUrl, accessToken = account.accessToken)
        val authorization = PlaybackRepository(applicationContext).authorizationHeader()

        // Known after the first step; used by the message when the phone runs full.
        var title = ""
        var size: Long? = null
        try {
            val item = api.libraryApi.getItem(itemId = UUID.fromString(itemId)).content
            title = item.name.orEmpty()
            // A tap on its notification opens the page of this movie or episode.
            val page = OpenRequest.Item(itemId, episode = item.type == BaseItemKind.EPISODE)
            // The head of the group first, so Android never shows this download on its own.
            showSummary()
            setForeground(foregroundInfo(title, page, progress = null))

            val folder = DownloadRepository.folder(applicationContext, itemId)
            // e.g. "mkv"; some servers name several, e.g. "mov,mp4,m4a".
            val container = item.mediaSources?.firstOrNull()?.container?.substringBefore(',') ?: "mkv"
            val fileName = "video.$container"
            val partFile = File(folder, "$fileName.part")

            // Before anything is loaded: is there room for the rest of the file, next to what the other running
            // downloads still need? If not, it does not start at all. Without a size, only the buffer is checked.
            size = item.mediaSources?.firstOrNull()?.size
            val othersNeed = downloads.active.first()
                .filter { it.itemId != itemId && it.state is DownloadState.Downloading }
                .sumOf { it.remainingBytes }
            val rest = size?.let { it - partFile.length() } ?: 0L
            if (!StorageSpace.reserve(applicationContext, rest + othersNeed)) throw NoSpaceException()

            OfflineInfo.save(applicationContext, item, folder)
            // The series page needs the series too. If that fails, the episode still loads; it is tried again later.
            item.seriesId?.let { seriesId -> runCatching { OfflineInfo.saveSeriesIfMissing(applicationContext, seriesId.toString()) } }

            var lastShown = 0L
            downloadFile(api.libraryApi.getDownloadUrl(item.id), partFile, authorization) { progress ->
                // At most once a second, so the notification and the page are not updated all the time.
                val now = System.currentTimeMillis()
                if (now - lastShown >= 1_000L) {
                    lastShown = now
                    setProgress(workDataOf(PROGRESS to (progress ?: -1f)))
                    // Again before each update: when the user wiped the notifications away, the head of the group
                    // is gone; without it, the downloads would come back one by one and only be grouped later.
                    showSummary()
                    setForeground(foregroundInfo(title, page, progress))
                }
            }
            val videoFile = File(folder, fileName)
            if (!partFile.renameTo(videoFile)) throw IOException("Could not rename $partFile")

            downloads.save(
                Download(
                    itemId = itemId,
                    serverId = account.serverId,
                    userId = account.userId,
                    seriesId = item.seriesId?.toString(),
                    seasonId = item.seasonId?.toString(),
                    fileName = fileName,
                    sizeBytes = videoFile.length(),
                ),
            )
            hideSummaryIfLast()
            Result.success()
        } catch (e: CancellationException) {
            hideSummaryIfLast()
            throw e
        } catch (e: Exception) {
            if (e is NoSpaceException || e.isDiskFull()) {
                // The phone is full: trying again would not help. Remove what was loaded and say why.
                DownloadRepository.folder(applicationContext, itemId).deleteRecursively()
                showNoSpace(title, size)
                hideSummaryIfLast()
                return@withContext Result.failure()
            }
            // No connection, server gone for a moment, ...: try again later, but not forever.
            hideSummaryIfLast()
            if (runAttemptCount < MAX_ATTEMPTS) {
                Result.retry()
            } else {
                DownloadRepository.folder(applicationContext, itemId).deleteRecursively()
                Result.failure()
            }
        }
    }

    /**
     * Loads [url] into [file]. A file that is already partly there is continued instead of loaded again.
     * [onProgress] gets the share loaded so far, from 0 to 1, or null when the size is unknown.
     */
    private suspend fun downloadFile(
        url: String,
        file: File,
        authorization: String,
        onProgress: suspend (Float?) -> Unit,
    ) {
        val already = if (file.exists()) file.length() else 0L
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            setRequestProperty("Authorization", authorization)
            if (already > 0) setRequestProperty("Range", "bytes=$already-")
            connectTimeout = 30_000
            readTimeout = 60_000
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Server answered $code")
            // 206: the server sends only the rest. 200: it sends everything again.
            val continuing = code == HttpURLConnection.HTTP_PARTIAL
            val start = if (continuing) already else 0L
            val total = connection.contentLengthLong.takeIf { it > 0 }?.plus(start)
            var loaded = start
            connection.inputStream.use { input ->
                FileOutputStream(file, continuing).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var checkedAt = loaded
                    while (true) {
                        // Stops here when the download is cancelled.
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        loaded += read
                        onProgress(total?.let { loaded.toFloat() / it })
                        // Every 32 MB: stop before the phone runs completely full, e.g. because another app filled it.
                        if (loaded - checkedAt >= 32L * 1024 * 1024) {
                            checkedAt = loaded
                            if (file.parentFile?.usableSpace?.let { it < StorageSpace.MIN_FREE_WHILE_LOADING_BYTES } == true) {
                                throw NoSpaceException()
                            }
                        }
                    }
                }
            }
            if (total != null && loaded < total) throw IOException("Connection ended early")
        } finally {
            connection.disconnect()
        }
    }

    /** Tells the user that [title] does not fit on the phone, also while the app is closed. */
    private fun showNoSpace(title: String, sizeBytes: Long?) {
        createChannel()
        val text = if (sizeBytes != null) {
            applicationContext.getString(
                R.string.download_no_space_text,
                title,
                Formatter.formatShortFileSize(applicationContext, sizeBytes),
            )
        } else {
            applicationContext.getString(R.string.download_no_space_text_unknown_size, title)
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(applicationContext.getString(R.string.download_no_space_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            // A tap opens "Manage downloads", where downloads can be deleted to make room.
            .setContentIntent(OpenRequest.Downloads.pendingIntent(applicationContext, id.hashCode() + 1))
            .setAutoCancel(true)
            .build()
        // Not the id of the progress notification, which is removed when the work ends.
        runCatching {
            applicationContext.getSystemService(NotificationManager::class.java).notify(id.hashCode() + 1, notification)
        }
    }

    /**
     * The head of the group of download notifications: Android shows all running downloads as one entry
     * that can be opened, with a progress bar per download. Shown whether the app is open or not.
     */
    private fun showSummary() {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(applicationContext.getString(R.string.download_notification_channel))
            // A tap on the head of the group opens "Manage downloads".
            .setContentIntent(OpenRequest.Downloads.pendingIntent(applicationContext, SUMMARY_ID))
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching { applicationContext.getSystemService(NotificationManager::class.java).notify(SUMMARY_ID, notification) }
    }

    /** Removes the head of the group when no other download is running any more. */
    private fun hideSummaryIfLast() {
        val running = runCatching {
            WorkManager.getInstance(applicationContext)
                .getWorkInfos(WorkQuery.fromStates(WorkInfo.State.RUNNING))
                .get()
                .any { it.id != id && it.tags.any { tag -> tag.startsWith(DownloadRepository.ITEM_TAG) } }
        }.getOrDefault(true)
        if (!running) applicationContext.getSystemService(NotificationManager::class.java).cancel(SUMMARY_ID)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            applicationContext.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.download_notification_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    /** The notification that keeps the download running while the app is closed. */
    private fun foregroundInfo(title: String, page: OpenRequest, progress: Float?): ForegroundInfo {
        createChannel()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentIntent(page.pendingIntent(applicationContext, id.hashCode()))
            .setContentTitle(title)
            .setContentText(applicationContext.getString(R.string.download_notification_text))
            .setProgress(100, ((progress ?: 0f) * 100).toInt(), progress == null)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            // All downloads together in one group that can be opened, see [showSummary].
            .setGroup(GROUP_KEY)
            .build()
        // Every download has its own notification.
        val notificationId = id.hashCode()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val ITEM_ID = "itemId"
        const val PROGRESS = "progress"
        private const val MAX_ATTEMPTS = 10
        private const val CHANNEL_ID = "downloads"
        private const val GROUP_KEY = "downloads"
        private const val SUMMARY_ID = 1
    }
}

/** Thrown when the phone has no room for (the rest of) a download. */
private class NoSpaceException : IOException("Not enough storage")

/** True when writing failed because the storage is full. */
private fun Throwable.isDiskFull(): Boolean =
    generateSequence(this) { it.cause }.any { it is ErrnoException && it.errno == OsConstants.ENOSPC }
