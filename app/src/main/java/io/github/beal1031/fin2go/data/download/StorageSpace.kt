package io.github.beal1031.fin2go.data.download

import android.content.Context
import android.os.storage.StorageManager

/** How much room downloads may take on the phone, and asking Android for it. */
internal object StorageSpace {
    /** Space that stays free on the phone after the downloads, so the phone itself does not run full. */
    const val BUFFER_BYTES = 1_000_000_000L

    /** While loading, a download stops when less than this is left, e.g. because another app filled the phone. */
    const val MIN_FREE_WHILE_LOADING_BYTES = 300_000_000L

    /**
     * What Android can give the download folder, also by removing cached files of other apps.
     * Falls back to the plain free space when Android cannot say it for this folder.
     */
    fun allocatable(context: Context): Long {
        val folder = DownloadRepository.root(context).apply { mkdirs() }
        return runCatching {
            val storage = context.getSystemService(StorageManager::class.java)
            storage.getAllocatableBytes(storage.getUuidForPath(folder))
        }.getOrElse { folder.usableSpace }
    }

    /**
     * Asks Android for [bytes] plus [BUFFER_BYTES] in the download folder. If needed, Android first removes
     * cached files of other apps to make room. False when it still does not fit.
     */
    fun reserve(context: Context, bytes: Long): Boolean {
        val needed = bytes.coerceAtLeast(0L) + BUFFER_BYTES
        if (allocatable(context) < needed) return false
        val folder = DownloadRepository.root(context)
        runCatching {
            val storage = context.getSystemService(StorageManager::class.java)
            storage.allocateBytes(storage.getUuidForPath(folder), needed)
        }
        return true
    }

    /** How many of [sizes], in this order, fit into [available] bytes. Unknown sizes count as nothing here. */
    fun fitting(sizes: List<Long?>, available: Long): Int {
        var left = available
        var count = 0
        for (size in sizes) {
            left -= size ?: 0L
            if (left < 0) break
            count++
        }
        return count
    }
}
