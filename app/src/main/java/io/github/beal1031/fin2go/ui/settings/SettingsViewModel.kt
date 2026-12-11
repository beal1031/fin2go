package io.github.beal1031.fin2go.ui.settings

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.beal1031.fin2go.R
import io.github.beal1031.fin2go.data.download.DownloadRepository
import io.github.beal1031.fin2go.data.download.StorageUsage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.ceil

/** Smallest and largest storage limit, and the step between two values. */
const val STORAGE_LIMIT_MIN_GB = 5
const val STORAGE_LIMIT_MAX_GB = 200
const val STORAGE_LIMIT_STEP_GB = 5

/** 1 GB as Android shows sizes, e.g. in the system settings. */
internal const val BYTES_PER_GB = 1_000_000_000L

/** The ways the app may play movies and episodes, with their name and explanation on the settings page. */
enum class PlaybackMode(@StringRes val title: Int, @StringRes val description: Int) {
    STRICT(R.string.settings_mode_strict, R.string.settings_mode_strict_text),
    MODERATE(R.string.settings_mode_moderate, R.string.settings_mode_moderate_text),
    OFF(R.string.settings_mode_off, R.string.settings_mode_off_text),
}

/**
 * The choices shown on the settings page, and the storage the downloads take.
 * [storage] is null until it is measured. [limitBlocked] is true after the user tried to set the limit
 * below what is already downloaded.
 */
data class SettingsState(
    val playbackMode: PlaybackMode = PlaybackMode.OFF,
    val mobileData: Boolean = false,
    val storageLimitGb: Int = 20,
    val autoDelete: Boolean = true,
    val storage: StorageUsage? = null,
    val limitBlocked: Boolean = false,
) {
    /** Downloaded plus what the waiting and running downloads will still take. */
    val takenBytes: Long get() = storage?.let { it.usedBytes + it.pendingBytes } ?: 0L

    /**
     * The limit cannot be lower than what is downloaded or still loading, rounded up to the next step.
     * So nothing that is already on its way has to be cancelled.
     */
    val minLimitGb: Int
        get() {
            val used = storage?.let { it.usedBytes + it.pendingBytes } ?: return STORAGE_LIMIT_MIN_GB
            val steps = ceil(used.toDouble() / BYTES_PER_GB / STORAGE_LIMIT_STEP_GB).toInt()
            return (steps * STORAGE_LIMIT_STEP_GB).coerceAtLeast(STORAGE_LIMIT_MIN_GB)
        }

    /** Nor higher than the downloads plus the free space of the phone. At least one step above the smallest. */
    val maxLimitGb: Int
        get() {
            val available = storage?.let { it.usedBytes + it.freeBytes } ?: return STORAGE_LIMIT_MAX_GB
            val steps = (available / BYTES_PER_GB / STORAGE_LIMIT_STEP_GB).toInt()
            return (steps * STORAGE_LIMIT_STEP_GB)
                .coerceAtMost(STORAGE_LIMIT_MAX_GB)
                .coerceAtLeast(minLimitGb + STORAGE_LIMIT_STEP_GB)
        }

    /** The limit as it is shown: the chosen one, but within what is possible right now. */
    val limitGb: Int get() = storageLimitGb.coerceIn(minLimitGb, maxLimitGb)
}

/**
 * Holds the choices of the settings page. For now they are not saved and nothing in the app reacts to them yet;
 * only the storage of the downloads is real.
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            DownloadRepository(application).storageUsage().collect { usage -> _state.update { it.copy(storage = usage) } }
        }
    }

    fun setPlaybackMode(mode: PlaybackMode) = _state.update { it.copy(playbackMode = mode) }

    fun setMobileData(on: Boolean) = _state.update { it.copy(mobileData = on) }

    fun setAutoDelete(on: Boolean) = _state.update { it.copy(autoDelete = on) }

    /** A value below what is already downloaded stops at that value and shows the hint to delete downloads. */
    fun setStorageLimit(gb: Int) = _state.update {
        it.copy(storageLimitGb = gb.coerceAtLeast(it.minLimitGb), limitBlocked = gb < it.minLimitGb)
    }
}
