package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.film.presentation.home.HomeRow
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.models.HomeSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.ProjectorCoral
import dev.jdtech.jellyfin.presentation.theme.ProjectorInk
import dev.jdtech.jellyfin.presentation.theme.ProjectorIvory
import dev.jdtech.jellyfin.presentation.theme.ProjectorLime
import java.util.UUID

@Composable
internal fun HomeFeature(
    item: FindroidItem,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
    onResume: (() -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val heroHeight = if (maxWidth > 600.dp) 382.dp else 288.dp
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(ProjectorInk)
                    .heightIn(min = heroHeight),
        ) {
            StudioArtwork(
                item.images.backdrop ?: item.images.showBackdrop ?: item.images.primary,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                Modifier.matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to ProjectorInk.copy(alpha = 0.04f),
                            0.42f to ProjectorInk.copy(alpha = 0.20f),
                            0.78f to ProjectorInk.copy(alpha = 0.86f),
                            1f to ProjectorInk,
                        ),
                    ),
            )
            Column(
                modifier =
                    Modifier.align(Alignment.BottomStart)
                        .widthIn(max = 480.dp)
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    item.name,
                    color = ProjectorIvory,
                    style = MaterialTheme.typography.displaySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val context =
                    when (item) {
                        is FindroidEpisode -> item.seriesName
                        is FindroidMovie -> item.genres.take(2).joinToString(" · ")
                        is FindroidShow -> item.genres.take(2).joinToString(" · ")
                        else -> ""
                    }
                if (context.isNotBlank()) {
                    Text(
                        context,
                        color = ProjectorCoral,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onResume != null && item.runtimeTicks > 0) {
                    LinearProgressIndicator(
                        progress = {
                            (item.playbackPositionTicks.toFloat() / item.runtimeTicks).coerceIn(
                                0f,
                                1f,
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        color = ProjectorLime,
                        trackColor = ProjectorIvory.copy(alpha = 0.24f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onResume ?: onDetails,
                        shape = MaterialTheme.shapes.medium,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = ProjectorLime,
                                contentColor = ProjectorInk,
                            ),
                    ) {
                        if (onResume != null) {
                            Icon(painterResource(CoreR.drawable.ic_play), contentDescription = null)
                        }
                        Text(
                            stringResource(
                                if (onResume == null) R.string.studio_details
                                else R.string.resume_playback,
                            ),
                            Modifier.padding(start = if (onResume == null) 0.dp else 8.dp),
                        )
                    }
                    if (onResume != null) {
                        TextButton(
                            onClick = onDetails,
                            colors = ButtonDefaults.textButtonColors(contentColor = ProjectorIvory),
                        ) {
                            Text(stringResource(R.string.studio_details))
                        }
                    }
                }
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
