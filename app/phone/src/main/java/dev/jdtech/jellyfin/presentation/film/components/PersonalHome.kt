package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import java.util.UUID
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun HomeFeatureCarousel(
    items: List<FindroidItem>,
    onDetails: (FindroidItem) -> Unit,
    onPlay: (FindroidItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { items.size })

    LaunchedEffect(items, pagerState) {
        if (items.size <= 1) return@LaunchedEffect
        while (true) {
            delay(7_500L)
            if (pagerState.isScrollInProgress) continue
            val next = (pagerState.currentPage + 1) % items.size
            // A user gesture can interrupt a scroll without stopping the timer.
            coroutineScope { launch { pagerState.animateScrollToPage(next) } }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalPager(
            state = pagerState,
            key = { items[it].id },
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val current = items[page]
            val playable = current is FindroidMovie || current is FindroidEpisode
            HomeFeature(
                item = current,
                onDetails = { onDetails(current) },
                onResume = if (playable) ({ onPlay(current) }) else null,
            )
        }
        if (items.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(items.size) { index ->
                    val active = pagerState.currentPage == index
                    val dotWidth by
                        animateDpAsState(
                            targetValue = if (active) 24.dp else 7.dp,
                            label = "hero_dot_width",
                        )
                    Box(
                        modifier =
                            Modifier.height(5.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                            alpha = 0.35f,
                                        ),
                                ),
                    )
                }
            }
        }
    }
}

@Composable
internal fun HomeFeature(
    item: FindroidItem,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
    onResume: (() -> Unit)? = null,
) {
    val bgColor = MaterialTheme.colorScheme.background
    val accentColor = MaterialTheme.colorScheme.primary
    val onAccentColor = MaterialTheme.colorScheme.onPrimary
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val heroHeight = if (maxWidth > 600.dp) 388.dp else 296.dp
        val heroShape = RoundedCornerShape(20.dp)
        val scrim =
            remember(bgColor) {
                Brush.verticalGradient(
                    0f to bgColor.copy(alpha = 0.06f),
                    0.38f to bgColor.copy(alpha = 0.26f),
                    0.74f to bgColor.copy(alpha = 0.88f),
                    1f to bgColor,
                )
            }
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .clip(heroShape)
                    .background(bgColor)
                    .border(1.dp, Color.White.copy(alpha = 0.10f), heroShape)
                    .heightIn(min = heroHeight),
        ) {
            StudioArtwork(
                item.images.backdrop ?: item.images.showBackdrop ?: item.images.primary,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                Modifier.matchParentSize()
                    .background(scrim),
            )
            Column(
                modifier =
                    Modifier.align(Alignment.BottomStart)
                        .widthIn(max = 500.dp)
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    item.name,
                    color = Color.White,
                    style = MaterialTheme.typography.displaySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val context =
                    when (item) {
                        is FindroidEpisode ->
                            "${item.seriesName} · S${item.parentIndexNumber} E${item.indexNumber}"
                        is FindroidMovie ->
                            listOfNotNull(
                                    item.productionYear?.toString(),
                                    item.genres.take(2).joinToString(" · ").takeIf {
                                        it.isNotBlank()
                                    },
                                )
                                .joinToString(" · ")
                        is FindroidShow ->
                            listOfNotNull(
                                    item.productionYear?.toString(),
                                    item.genres.take(2).joinToString(" · ").takeIf {
                                        it.isNotBlank()
                                    },
                                )
                                .joinToString(" · ")
                        else -> ""
                    }
                if (context.isNotBlank()) {
                    Text(
                        context,
                        color = Color.White.copy(alpha = 0.82f),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onResume != null && item.playbackPositionTicks > 0 && item.runtimeTicks > 0) {
                    LinearProgressIndicator(
                        progress = {
                            (item.playbackPositionTicks.toFloat() / item.runtimeTicks).coerceIn(
                                0f,
                                1f,
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                        color = accentColor,
                        trackColor = Color.White.copy(alpha = 0.24f),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = onResume ?: onDetails,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = accentColor,
                                contentColor = onAccentColor,
                            ),
                    ) {
                        if (onResume != null) {
                            Icon(painterResource(CoreR.drawable.ic_play), contentDescription = null)
                        }
                        Text(
                            stringResource(
                                if (onResume == null) R.string.studio_details
                                else if (item.playbackPositionTicks > 0) R.string.resume_playback
                                else CoreR.string.play,
                            ),
                            Modifier.padding(start = if (onResume == null) 0.dp else 8.dp),
                        )
                    }
                    if (onResume != null) {
                        OutlinedButton(
                            onClick = onDetails,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                            colors =
                                ButtonDefaults.outlinedButtonColors(
                                    containerColor = bgColor.copy(alpha = 0.84f),
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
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
