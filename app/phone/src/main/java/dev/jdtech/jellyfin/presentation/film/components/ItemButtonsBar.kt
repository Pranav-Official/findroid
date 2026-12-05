package dev.jdtech.jellyfin.presentation.film.components

import android.app.DownloadManager
import android.os.Environment
import android.os.StatFs
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ItemButtonsBar(
    item: FindroidItem,
    onPlayClick: (startFromBeginning: Boolean) -> Unit,
    onMarkAsPlayedClick: () -> Unit,
    onMarkAsFavoriteClick: () -> Unit,
    onDownloadClick: (storageIndex: Int) -> Unit,
    onDownloadCancelClick: () -> Unit,
    onDownloadDeleteClick: () -> Unit,
    onTrailerClick: (uri: String) -> Unit,
    modifier: Modifier = Modifier,
    downloaderState: DownloaderState? = null,
    canPlay: Boolean = true,
    showWatchLater: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val trailerUri =
        when (item) {
            is FindroidMovie -> {
                item.trailer
            }
            is FindroidShow -> {
                item.trailer
            }
            else -> null
        }

    var storageSelectionDialogOpen by remember { mutableStateOf(false) }
    var cancelDownloadDialogOpen by remember { mutableStateOf(false) }
    var deleteDownloadDialogOpen by remember { mutableStateOf(false) }

    var selectedStorageIndex by remember { mutableIntStateOf(0) }
    var storageLocations by remember { mutableStateOf(emptyArray<File>()) }
    var storageLabels by remember { mutableStateOf(emptyList<String>()) }

    LaunchedEffect(Unit) {
        storageLocations =
            withContext(Dispatchers.IO) { context.getExternalFilesDirs(null) ?: emptyArray() }
    }
    LaunchedEffect(storageSelectionDialogOpen, storageLocations) {
        if (storageSelectionDialogOpen) {
            storageLabels =
                withContext(Dispatchers.IO) {
                    storageLocations.map { dir ->
                        val locationStringRes =
                            if (Environment.isExternalStorageRemovable(dir)) CoreR.string.external
                            else CoreR.string.internal
                        val locationString = context.getString(locationStringRes)

                        val stat = StatFs(dir.path)
                        val availableMegaBytes = stat.availableBytes.div(1000000)
                        context.getString(
                            CoreR.string.storage_name,
                            locationString,
                            availableMegaBytes,
                        )
                    }
                }
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayButton(
                item = item,
                onClick = { onPlayClick(false) },
                modifier = Modifier.weight(1f),
                enabled = item.canPlay && canPlay,
            )
            if (item.playbackPositionTicks > 0) {
                TitleAction(
                    icon = CoreR.drawable.ic_rotate_ccw,
                    label = stringResource(R.string.studio_restart_playback),
                    enabled = item.canPlay && canPlay,
                    onClick = { onPlayClick(true) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showWatchLater) WatchLaterButton(item.id)
            TitleAction(
                icon =
                    if (item.favorite) CoreR.drawable.ic_heart_filled else CoreR.drawable.ic_heart,
                label =
                    stringResource(
                        if (item.favorite) CoreR.string.remove_from_favorites
                        else CoreR.string.add_to_favorites,
                    ),
                selected = item.favorite,
                onClick = onMarkAsFavoriteClick,
            )
            TitleAction(
                icon = CoreR.drawable.ic_check,
                label =
                    stringResource(
                        if (item.played) CoreR.string.unmark_as_played
                        else CoreR.string.mark_as_played,
                    ),
                selected = item.played,
                onClick = onMarkAsPlayedClick,
            )
            trailerUri?.let { uri ->
                TitleAction(
                    CoreR.drawable.ic_film,
                    stringResource(CoreR.string.watch_trailer),
                    onClick = { onTrailerClick(uri) },
                )
            }
            if (downloaderState != null && !downloaderState.isDownloading) {
                if (item.isDownloaded()) {
                    TitleAction(
                        CoreR.drawable.ic_trash,
                        stringResource(CoreR.string.delete_download),
                        onClick = { deleteDownloadDialogOpen = true },
                    )
                } else if (item.canDownload) {
                    TitleAction(
                        CoreR.drawable.ic_download,
                        stringResource(CoreR.string.download_button_description),
                        onClick = {
                            scope.launch {
                                val fresh =
                                    withContext(Dispatchers.IO) {
                                        context.getExternalFilesDirs(null) ?: emptyArray()
                                    }
                                storageLocations = fresh
                                if (fresh.size > 1) {
                                    storageSelectionDialogOpen = true
                                } else {
                                    selectedStorageIndex = 0
                                    onDownloadClick(selectedStorageIndex)
                                }
                            }
                        },
                    )
                }
            }
        }
        if (downloaderState != null) {
            AnimatedVisibility(downloaderState.isDownloading) {
                Column {
                    DownloaderCard(
                        state = downloaderState,
                        onCancelClick = { cancelDownloadDialogOpen = true },
                        onRetryClick = { onDownloadClick(selectedStorageIndex) },
                    )
                    Spacer(Modifier.height(MaterialTheme.spacings.small))
                }
            }
        }
    }
    if (storageSelectionDialogOpen) {
        StorageSelectionDialog(
            storageLocations = storageLabels,
            onSelect = { storageIndex ->
                selectedStorageIndex = storageIndex
                onDownloadClick(selectedStorageIndex)
                storageSelectionDialogOpen = false
            },
            onDismiss = { storageSelectionDialogOpen = false },
        )
    }
    if (cancelDownloadDialogOpen) {
        CancelDownloadDialog(
            onCancel = {
                onDownloadCancelClick()
                cancelDownloadDialogOpen = false
            },
            onDismiss = { cancelDownloadDialogOpen = false },
        )
    }
    if (deleteDownloadDialogOpen) {
        DeleteDownloadDialog(
            onDelete = {
                onDownloadDeleteClick()
                deleteDownloadDialogOpen = false
            },
            onDismiss = { deleteDownloadDialogOpen = false },
        )
    }
}

@Composable
private fun TitleAction(
    icon: Int,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.size(52.dp),
        colors =
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor =
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainer,
                contentColor =
                    if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Icon(painterResource(icon), contentDescription = label)
    }
}

@Preview(showBackground = true)
@Composable
private fun ItemButtonsBarPreview() {
    FindroidTheme {
        ItemButtonsBar(
            item = dummyEpisode,
            onPlayClick = {},
            onMarkAsPlayedClick = {},
            onMarkAsFavoriteClick = {},
            onDownloadClick = {},
            onDownloadCancelClick = {},
            onDownloadDeleteClick = {},
            onTrailerClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ItemButtonsBarDownloadingPreview() {
    FindroidTheme {
        ItemButtonsBar(
            item = dummyEpisode,
            downloaderState =
                DownloaderState(status = DownloadManager.STATUS_RUNNING, progress = 0.3f),
            onPlayClick = {},
            onMarkAsPlayedClick = {},
            onMarkAsFavoriteClick = {},
            onDownloadClick = {},
            onDownloadCancelClick = {},
            onDownloadDeleteClick = {},
            onTrailerClick = {},
        )
    }
}
