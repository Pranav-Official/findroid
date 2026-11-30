package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.film.presentation.home.HomeRow
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.HomeSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.spacings
import java.util.UUID

@Composable
internal fun ResumeCard(item: FindroidItem, modifier: Modifier = Modifier, onResume: () -> Unit) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .heightIn(min = 212.dp),
    ) {
        AsyncImage(
            model = item.images.backdrop ?: item.images.showBackdrop ?: item.images.primary,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)),
                    ),
                ),
        )
        Column(
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(MaterialTheme.spacings.default),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            if (item is FindroidEpisode) {
                Text(
                    item.seriesName,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Text(
                item.name,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.runtimeTicks > 0) {
                LinearProgressIndicator(
                    progress = {
                        (item.playbackPositionTicks.toFloat() / item.runtimeTicks).coerceIn(0f, 1f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Button(onClick = onResume) {
                Icon(painterResource(CoreR.drawable.ic_play), contentDescription = null)
                Text(
                    stringResource(R.string.resume_playback),
                    Modifier.padding(start = MaterialTheme.spacings.small),
                )
            }
        }
    }
}

@Composable
internal fun HomeLayoutDialog(
    rows: List<HomeRow>,
    onDismiss: () -> Unit,
    onSave: (List<HomeRow>) -> Unit,
) {
    var order by remember(rows) { mutableStateOf(rows) }

    fun move(from: Int, to: Int) {
        val updated = order.toMutableList()
        updated.add(to, updated.removeAt(from))
        order = updated
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.customize_home)) },
        text = {
            Column {
                order.forEachIndexed { index, row ->
                    val label = stringResource(row.label)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        IconButton(onClick = { move(index, index - 1) }, enabled = index > 0) {
                            Icon(
                                painterResource(CoreR.drawable.ic_chevron_up),
                                stringResource(R.string.move_home_row_up, label),
                            )
                        }
                        IconButton(
                            onClick = { move(index, index + 1) },
                            enabled = index < order.lastIndex,
                        ) {
                            Icon(
                                painterResource(CoreR.drawable.ic_chevron_down),
                                stringResource(R.string.move_home_row_down, label),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(order) }) {
                Text(stringResource(R.string.save_home_layout))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

private val HomeRow.label: Int
    get() =
        when (this) {
            HomeRow.CONTINUE_WATCHING -> FilmR.string.continue_watching
            HomeRow.NEXT_UP -> FilmR.string.next_up
            HomeRow.RECENTLY_ADDED -> R.string.recently_added_home
            HomeRow.WATCH_LATER -> R.string.watch_later
        }

private val watchLaterId = UUID.fromString("79b12269-cf1b-46a2-8f2d-494fde72db7f")

internal fun watchLaterSection(items: List<FindroidItem>) =
    HomeSection(watchLaterId, UiText.StringResource(R.string.watch_later), items)
