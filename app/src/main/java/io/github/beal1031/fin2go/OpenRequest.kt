package io.github.beal1031.fin2go

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** A page the app should open when it is started from a notification. */
sealed interface OpenRequest {
    /** The detail page of a movie, or of an episode when [episode]. */
    data class Item(val id: String, val episode: Boolean) : OpenRequest

    /** The page "Manage downloads". */
    data object Downloads : OpenRequest

    /**
     * What a tap on a notification does: brings the app to the front and opens this page.
     * [requestCode] keeps the taps of different notifications apart.
     */
    fun pendingIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            // An open app is reused (see MainActivity.onNewIntent) instead of starting a second one.
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        when (this) {
            is Item -> intent.putExtra(EXTRA_ITEM_ID, id).putExtra(EXTRA_EPISODE, episode)
            Downloads -> intent.putExtra(EXTRA_DOWNLOADS, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val EXTRA_ITEM_ID = "open.itemId"
        private const val EXTRA_EPISODE = "open.episode"
        private const val EXTRA_DOWNLOADS = "open.downloads"

        /** The page an intent from [pendingIntent] asks for, or null for a normal start. */
        fun from(intent: Intent?): OpenRequest? {
            if (intent == null) return null
            if (intent.getBooleanExtra(EXTRA_DOWNLOADS, false)) return Downloads
            val id = intent.getStringExtra(EXTRA_ITEM_ID) ?: return null
            return Item(id, intent.getBooleanExtra(EXTRA_EPISODE, false))
        }
    }
}
