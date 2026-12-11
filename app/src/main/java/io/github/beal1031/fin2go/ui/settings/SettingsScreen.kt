package io.github.beal1031.fin2go.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.beal1031.fin2go.R
import io.github.beal1031.fin2go.data.download.StorageUsage
import io.github.beal1031.fin2go.ui.PREVIEW_PHONE
import io.github.beal1031.fin2go.ui.PreviewImage
import io.github.beal1031.fin2go.ui.WithPreviewImages
import io.github.beal1031.fin2go.ui.components.AppTopBar
import io.github.beal1031.fin2go.ui.theme.Fin2goTheme
import kotlin.math.roundToInt

/** Connects the ViewModel to the UI. Used by the app. */
@Composable
fun SettingsScreen(
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsState()
    SettingsContent(
        state = state,
        onPlaybackModeChange = viewModel::setPlaybackMode,
        onMobileDataChange = viewModel::setMobileData,
        onAutoDeleteChange = viewModel::setAutoDelete,
        onStorageLimitChange = viewModel::setStorageLimit,
        onOpenDownloads = onOpenDownloads,
        modifier = modifier,
    )
}

/** The pure UI: the settings in groups, at most 400dp wide and centered. The top bar is above it, in AppNavigation. */
@Composable
fun SettingsContent(
    state: SettingsState,
    onPlaybackModeChange: (PlaybackMode) -> Unit,
    onMobileDataChange: (Boolean) -> Unit,
    onAutoDeleteChange: (Boolean) -> Unit,
    onStorageLimitChange: (Int) -> Unit,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth().padding(bottom = 16.dp)) {
            SectionTitle(stringResource(R.string.settings_playback))
            // selectableGroup: screen readers announce the modes as one group where only one can be chosen.
            Column(modifier = Modifier.selectableGroup()) {
                PlaybackMode.entries.forEach { mode ->
                    ListItem(
                        headlineContent = { Text(stringResource(mode.title)) },
                        supportingContent = { Text(stringResource(mode.description)) },
                        // onClick = null: the whole row reacts to the tap, not only the button.
                        leadingContent = { RadioButton(selected = state.playbackMode == mode, onClick = null) },
                        colors = transparentRow(),
                        modifier = Modifier.selectable(
                            selected = state.playbackMode == mode,
                            role = Role.RadioButton,
                            onClick = { onPlaybackModeChange(mode) },
                        ),
                    )
                }
            }

            SectionTitle(stringResource(R.string.settings_downloads))
            SwitchRow(
                title = stringResource(R.string.settings_mobile_data),
                text = stringResource(R.string.settings_mobile_data_text),
                checked = state.mobileData,
                onCheckedChange = onMobileDataChange,
            )
            SwitchRow(
                title = stringResource(R.string.settings_auto_delete),
                text = stringResource(R.string.settings_auto_delete_text),
                checked = state.autoDelete,
                onCheckedChange = onAutoDeleteChange,
            )
            StorageLimit(state = state, onStorageLimitChange = onStorageLimitChange)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_manage_downloads)) },
                trailingContent = { Icon(painter = painterResource(R.drawable.ic_chevron_right), contentDescription = null) },
                colors = transparentRow(),
                modifier = Modifier.clickable(onClick = onOpenDownloads),
            )
        }
    }
}

/**
 * The storage limit: its value, a slider in steps of 5 GB, and a bar with how much of it the downloads take.
 * The slider cannot go below what is downloaded; trying it shows how to get lower.
 */
@Composable
private fun StorageLimit(state: SettingsState, onStorageLimitChange: (Int) -> Unit) {
    val context = LocalContext.current
    ListItem(
        headlineContent = { Text(stringResource(R.string.settings_storage_limit)) },
        supportingContent = { Text(stringResource(R.string.settings_storage_limit_text)) },
        trailingContent = { Text(stringResource(R.string.settings_storage_limit_value, state.limitGb)) },
        colors = transparentRow(),
    )
    Slider(
        value = state.limitGb.toFloat(),
        onValueChange = { value ->
            onStorageLimitChange((value / STORAGE_LIMIT_STEP_GB).roundToInt() * STORAGE_LIMIT_STEP_GB)
        },
        valueRange = STORAGE_LIMIT_MIN_GB.toFloat()..state.maxLimitGb.toFloat(),
        // Number of stops between the two ends, so the slider moves in steps of 5 GB.
        steps = ((state.maxLimitGb - STORAGE_LIMIT_MIN_GB) / STORAGE_LIMIT_STEP_GB - 1).coerceAtLeast(0),
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    val storage = state.storage ?: return
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val limitBytes = (state.limitGb * BYTES_PER_GB).toFloat()
        StorageBar(
            downloaded = storage.usedBytes / limitBytes,
            loading = storage.pendingBytes / limitBytes,
        )
        Text(
            text = stringResource(
                R.string.settings_storage_usage,
                Formatter.formatShortFileSize(context, state.takenBytes),
                stringResource(R.string.settings_storage_limit_value, state.limitGb),
                Formatter.formatShortFileSize(context, storage.freeBytes),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (storage.pendingBytes > 0) {
            Text(
                text = stringResource(R.string.settings_storage_pending, Formatter.formatShortFileSize(context, storage.pendingBytes)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.limitBlocked) {
            Text(
                text = stringResource(R.string.settings_storage_blocked, Formatter.formatShortFileSize(context, state.takenBytes)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * How full the storage limit is: the [downloaded] share in full color, after it the share that is
 * still [loading] lighter, as it is already taken. Both from 0 to 1 of the limit.
 */
@Composable
private fun StorageBar(downloaded: Float, loading: Float) {
    val color = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(ProgressIndicatorDefaults.linearTrackColor),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth((downloaded + loading).coerceIn(0f, 1f))
                .fillMaxHeight()
                .background(color.copy(alpha = 0.4f)),
        )
        Box(modifier = Modifier.fillMaxWidth(downloaded.coerceIn(0f, 1f)).fillMaxHeight().background(color))
    }
}

/** Heading of a group of settings. Also used on the page "Manage downloads". */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

/** A setting that is on or off. The whole row switches, not only the switch. */
@Composable
private fun SwitchRow(title: String, text: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(text) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = transparentRow(),
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
    )
}

/** Rows without their own background, so the page background shows through. Also used on "Manage downloads". */
@Composable
internal fun transparentRow(): ListItemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

// --- Previews: one per state of the page ---

/** 12.4 GB downloaded, 87 GB still free on the phone. */
private val sampleStorage = StorageUsage(usedBytes = 12_400_000_000, freeBytes = 87_000_000_000)

@Composable
private fun SettingsPreview(state: SettingsState) {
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
                        title = stringResource(R.string.settings),
                        onBack = {},
                    )
                    SettingsContent(
                        state = state,
                        onPlaybackModeChange = {},
                        onMobileDataChange = {},
                        onAutoDeleteChange = {},
                        onStorageLimitChange = {},
                        onOpenDownloads = {},
                    )
                }
            }
        }
    }
}

@Preview(name = "1 Start values", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun SettingsDefaultPreview() = SettingsPreview(SettingsState(storage = sampleStorage))

@Preview(name = "1b German", showSystemUi = true, device = PREVIEW_PHONE, locale = "de")
@Preview(name = "1c French", showSystemUi = true, device = PREVIEW_PHONE, locale = "fr")
@Preview(name = "1d Luxembourgish", showSystemUi = true, device = PREVIEW_PHONE, locale = "lb")
@Composable
private fun SettingsLanguagesPreview() = SettingsPreview(SettingsState(storage = sampleStorage))

@Preview(name = "2 Everything changed", showSystemUi = true, device = PREVIEW_PHONE)
@Composable
private fun SettingsChangedPreview() = SettingsPreview(
    SettingsState(
        playbackMode = PlaybackMode.STRICT,
        mobileData = true,
        storageLimitGb = 50,
        autoDelete = false,
        storage = sampleStorage,
    ),
)

@Preview(name = "2b Downloads still loading: lighter part of the bar", showSystemUi = true, device = PREVIEW_PHONE)
@Preview(name = "2c German", showSystemUi = true, device = PREVIEW_PHONE, locale = "de")
@Composable
private fun SettingsPendingPreview() = SettingsPreview(
    SettingsState(storage = sampleStorage.copy(pendingBytes = 4_300_000_000)),
)

@Preview(name = "3 Limit below the downloads: hint", showSystemUi = true, device = PREVIEW_PHONE)
@Preview(name = "3b German", showSystemUi = true, device = PREVIEW_PHONE, locale = "de")
@Preview(name = "3c French", showSystemUi = true, device = PREVIEW_PHONE, locale = "fr")
@Preview(name = "3d Luxembourgish", showSystemUi = true, device = PREVIEW_PHONE, locale = "lb")
@Composable
private fun SettingsBlockedPreview() = SettingsPreview(
    SettingsState(storageLimitGb = 15, storage = sampleStorage, limitBlocked = true),
)
