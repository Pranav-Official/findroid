package dev.jdtech.jellyfin.presentation.seerr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.presentation.film.components.Direction
import dev.jdtech.jellyfin.presentation.film.components.ItemCard
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.theme.synopsisTextStyle
import java.io.IOException

internal sealed interface MergedLibrarySeason {
    val seasonNumber: Int

    data class Library(val season: FindroidSeason) : MergedLibrarySeason {
        override val seasonNumber: Int
            get() = season.indexNumber
    }

    data class Seerr(val season: SeerrSeason) : MergedLibrarySeason {
        override val seasonNumber: Int
            get() = season.number
    }
}

private fun seasonSortOrder(number: Int): Int = if (number == 0) Int.MAX_VALUE else number

internal fun mergeLibrarySeasons(
    librarySeasons: List<FindroidSeason>,
    seerrTitle: SeerrTitle?,
): List<MergedLibrarySeason> {
    if (seerrTitle == null) return librarySeasons.map(MergedLibrarySeason::Library)
    val libraryNumbers = librarySeasons.map { it.indexNumber }.toSet()
    val merged = buildList {
        librarySeasons.forEach { add(MergedLibrarySeason.Library(it)) }
        seerrTitle.seasons.forEach { season ->
            if (season.number !in libraryNumbers) {
                add(MergedLibrarySeason.Seerr(season))
            }
        }
    }
    return merged.sortedBy { seasonSortOrder(it.seasonNumber) }
}

@Composable
internal fun LibraryCombinedSeasonsSection(
    librarySeasons: List<FindroidSeason>,
    seerrState: LibrarySeerrState,
    paddingStart: Dp,
    paddingEnd: Dp,
    onOpenSeason: (FindroidItem) -> Unit,
    viewModel: LibrarySeerrViewModel,
) {
    val seerrTitle = seerrState.title
    val connection = seerrState.connection
    val merged = remember(librarySeasons, seerrTitle) { mergeLibrarySeasons(librarySeasons, seerrTitle) }
    if (merged.isEmpty()) return

    val blocked = seerrTitle?.status == 6
    val missingEntries =
        remember(merged) { merged.filterIsInstance<MergedLibrarySeason.Seerr>() }
    val requestableNumbers =
        remember(missingEntries, blocked) {
            if (blocked) emptyList()
            else missingEntries.filter { it.season.status !in 2..5 }.map { it.seasonNumber }
        }
    val hasMissing = missingEntries.isNotEmpty()
    val chooseSeasons = connection?.partial ?: true

    var chosen by remember(requestableNumbers) { mutableStateOf(requestableNumbers.toSet()) }
    var confirmSeasons by remember(seerrTitle?.key) { mutableStateOf<List<Int>?>(null) }

    Column(modifier = Modifier.padding(start = paddingStart, end = paddingEnd)) {
        Text(
            text = stringResource(CoreR.string.seasons),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(MaterialTheme.spacings.small))
    }
    LazyRow(
        contentPadding = PaddingValues(start = paddingStart, end = paddingEnd),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
    ) {
        items(
            items = merged,
            key = { entry ->
                when (entry) {
                    is MergedLibrarySeason.Library -> entry.season.id
                    is MergedLibrarySeason.Seerr -> Pair("seerr", entry.season.number)
                }
            },
            contentType = {
                if (it is MergedLibrarySeason.Library) "library-season" else "seerr-season"
            },
        ) { entry ->
            when (entry) {
                is MergedLibrarySeason.Library -> {
                    Box {
                        ItemCard(
                            item = entry.season,
                            direction = Direction.VERTICAL,
                            onClick = onOpenSeason,
                        )
                        if (hasMissing) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border =
                                    BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                    ),
                                modifier =
                                    Modifier.align(Alignment.TopStart)
                                        .padding(MaterialTheme.spacings.small),
                            ) {
                                Text(
                                    text = stringResource(R.string.seerr_in_library),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                is MergedLibrarySeason.Seerr -> {
                    val season = entry.season
                    val canRequest = !blocked && season.status !in 2..5 && connection != null
                    val statusText =
                        when {
                            blocked -> stringResource(R.string.seerr_blocked)
                            canRequest -> stringResource(R.string.seerr_request_badge)
                            else ->
                                season.status.mediaLabel()?.let { stringResource(it) }
                                    ?: stringResource(R.string.seerr_requested)
                        }
                    val titleText = season.name.ifBlank { seasonName(season.number) }
                    val subtitleText =
                        listOfNotNull(
                            season.episodeCount
                                .takeIf { it > 0 }
                                ?.let { pluralStringResource(R.plurals.seerr_episode_count, it, it) },
                            if (canRequest) stringResource(R.string.seerr_not_in_library) else null,
                        )
                            .joinToString(" · ")
                    Column(
                        modifier =
                            Modifier.width(132.dp)
                                .alpha(if (canRequest) 1f else 0.78f)
                                .clip(MaterialTheme.shapes.small)
                                .clickable(enabled = canRequest && !seerrState.sending) {
                                    confirmSeasons =
                                        if (chooseSeasons) listOf(season.number) else emptyList()
                                },
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            border =
                                BorderStroke(
                                    1.dp,
                                    if (canRequest) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                        ) {
                            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                                SeerrArt(
                                    source = season.poster ?: seerrTitle?.poster,
                                    fallback = seerrTitle?.poster,
                                    modifier = Modifier.matchParentSize(),
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color =
                                        if (canRequest) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.secondaryContainer,
                                    border =
                                        if (canRequest) null
                                        else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier =
                                        Modifier.align(Alignment.BottomStart)
                                            .padding(MaterialTheme.spacings.small),
                                ) {
                                    Text(
                                        text = statusText,
                                        color =
                                            if (canRequest) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSecondaryContainer,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier =
                                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(MaterialTheme.spacings.extraSmall))
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (subtitleText.isNotBlank()) {
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(MaterialTheme.spacings.medium))

    if (
        seerrTitle != null &&
            connection != null &&
            (requestableNumbers.isNotEmpty() ||
                seerrState.receipt != null ||
                seerrState.requestError.isNotEmpty())
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier =
                Modifier.fillMaxWidth()
                    .padding(start = paddingStart, end = paddingEnd),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_studio_compass),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.seerr_more_seasons),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    text =
                        if (requestableNumbers.isNotEmpty()) {
                            pluralStringResource(
                                R.plurals.seerr_missing_seasons_hint,
                                requestableNumbers.size,
                                requestableNumbers.size,
                            )
                        } else {
                            stringResource(R.string.seerr_all_requested_hint)
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (chooseSeasons && requestableNumbers.size > 1) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        requestableNumbers.forEach { number ->
                            val selected = number in chosen
                            FilterChip(
                                selected = selected,
                                enabled = !seerrState.sending,
                                onClick = {
                                    chosen = if (selected) chosen - number else chosen + number
                                },
                                label = { Text(seasonName(number)) },
                            )
                        }
                    }
                }
                if (requestableNumbers.isNotEmpty()) {
                    val selectedList = requestableNumbers.filter { it in chosen }
                    val buttonLabel =
                        when {
                            seerrState.sending -> stringResource(R.string.seerr_sending)
                            !chooseSeasons -> stringResource(R.string.seerr_request_missing_seasons)
                            selectedList.size == 1 ->
                                stringResource(
                                    R.string.seerr_request_single_season,
                                    seasonName(selectedList.first()),
                                )
                            else ->
                                pluralStringResource(
                                    R.plurals.seerr_request_seasons,
                                    selectedList.size,
                                    selectedList.size,
                                )
                        }
                    Button(
                        onClick = {
                            confirmSeasons = if (chooseSeasons) selectedList else emptyList()
                        },
                        enabled = !seerrState.sending && (!chooseSeasons || selectedList.isNotEmpty()),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(buttonLabel)
                    }
                }
                if (seerrState.requestError.isNotEmpty()) {
                    Text(
                        text = seerrState.requestError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                seerrState.receipt?.let { receipt ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.seerr_sent),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = stringResource(receipt.requestLabel()),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(MaterialTheme.spacings.medium))
    }

    val pendingSeasons = confirmSeasons
    if (pendingSeasons != null && seerrTitle != null && connection != null) {
        SeerrConfirmDialog(
            title = seerrTitle,
            connection = connection,
            selectionLabel =
                if (chooseSeasons && pendingSeasons.isNotEmpty()) {
                    pendingSeasons.sorted().map { seasonName(it) }.joinToString(", ")
                } else {
                    stringResource(R.string.seerr_all_seasons)
                },
            loadQuality = { viewModel.quality(connection, seerrTitle) },
            onDismiss = { confirmSeasons = null },
            onConfirm = { quality ->
                confirmSeasons = null
                viewModel.requestSeasons(pendingSeasons, quality)
            },
        )
    }
}

@Composable
internal fun LibrarySeerrMetadataSection(
    seerrState: LibrarySeerrState,
    paddingStart: Dp,
    paddingEnd: Dp,
    viewModel: LibrarySeerrViewModel,
) {
    if (!seerrState.connected) return
    val connection = seerrState.connection ?: return
    val title = seerrState.title
    if (title == null && !seerrState.loading && seerrState.error.isEmpty()) return

    Column(
        modifier =
            Modifier.fillMaxWidth()
                .padding(start = paddingStart, end = paddingEnd),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(Modifier.height(MaterialTheme.spacings.small))
        HorizontalDivider()
        Spacer(Modifier.height(MaterialTheme.spacings.small))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_studio_compass),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = stringResource(R.string.seerr_from_seerr),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            title?.status?.mediaLabel()?.let { labelId ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color =
                        if (title.status == 5) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = stringResource(labelId),
                        color =
                            if (title.status == 5) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSecondaryContainer,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (seerrState.loading && title == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (seerrState.error.isNotEmpty() && title == null) {
            Text(
                text = stringResource(R.string.seerr_load_failed, seerrState.error),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = viewModel::retry) {
                Text(stringResource(R.string.seerr_retry))
            }
        }
        if (title != null) {
            SeerrMetadataSummary(title)
            SeerrMetadata(title, connection, viewModel)
        }
    }
}

@Composable
internal fun LibrarySeerrPreviewOverlay(
    seerrState: LibrarySeerrState,
    viewModel: LibrarySeerrViewModel,
) {
    val title = seerrState.preview ?: return
    val connection = seerrState.connection ?: return
    BackHandler { viewModel.closePreview() }

    var confirm by remember(title.key) { mutableStateOf(false) }
    val eligible = title.canRequest()
    val selectSeasons = title.kind == "tv" && connection.partial && title.seasons.isNotEmpty()
    val count = seerrState.previewSeasons.size
    val selectedNames =
        title.seasons.filter { it.number in seerrState.previewSeasons }.map { seasonName(it.number) }
    val surface = MaterialTheme.colorScheme.surface
    val detailScroll = remember(title.key) { androidx.compose.foundation.ScrollState(0) }

    Surface(modifier = Modifier.fillMaxSize(), color = surface) {
        Column(Modifier.fillMaxSize().verticalScroll(detailScroll)) {
            SeerrArt(
                title.backdrop ?: title.poster,
                Modifier.fillMaxWidth().aspectRatio(1.65f),
                fallback = title.poster,
            ) {
                Box(
                    Modifier.matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Transparent,
                                    surface,
                                ),
                            ),
                        ),
                )
                Surface(
                    onClick = viewModel::closePreview,
                    modifier = Modifier.align(Alignment.TopStart).padding(16.dp).heightIn(min = 48.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.76f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painterResource(CoreR.drawable.ic_arrow_left),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            stringResource(R.string.seerr_back),
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            Column(
                Modifier.padding(horizontal = 22.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp),
            ) {
                Text(
                    seerrMeta(title),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    title.name,
                    style =
                        if (title.name.length > 58) MaterialTheme.typography.headlineSmall
                        else MaterialTheme.typography.headlineLarge,
                )
                title.status.mediaLabel()?.let {
                    Text(stringResource(it), color = MaterialTheme.colorScheme.primary)
                }
                SeerrMetadataSummary(title)
                if (title.overview.isNotBlank()) Text(title.overview, style = synopsisTextStyle)
                if (!seerrState.previewReady && seerrState.previewBusy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (seerrState.previewError.isNotEmpty()) {
                    Text(seerrState.previewError, color = MaterialTheme.colorScheme.error)
                    if (!seerrState.previewReady) {
                        TextButton(onClick = { viewModel.open(title) }) {
                            Text(stringResource(R.string.seerr_retry))
                        }
                    }
                }
                if (seerrState.previewReady && selectSeasons) {
                    Text(
                        stringResource(R.string.seerr_seasons),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(Modifier.padding(6.dp)) {
                            title.seasons.forEach { season ->
                                val allowed =
                                    seerrState.previewReceipt == null &&
                                        !seerrState.previewBusy &&
                                        season.status !in 2..5 &&
                                        eligible
                                val checked = season.number in seerrState.previewSeasons
                                Row(
                                    Modifier.fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .toggleable(checked, enabled = allowed, role = Role.Checkbox) {
                                            viewModel.togglePreviewSeason(season.number)
                                        }
                                        .padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked, onCheckedChange = null, enabled = allowed)
                                    Text(seasonName(season.number), Modifier.weight(1f))
                                    season.status.mediaLabel()?.let {
                                        Text(
                                            stringResource(it),
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val receipt = seerrState.previewReceipt
                if (receipt != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                stringResource(R.string.seerr_sent),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(stringResource(receipt.requestLabel()))
                        }
                    }
                } else if (seerrState.previewReady && eligible) {
                    val label =
                        when {
                            seerrState.previewBusy -> stringResource(R.string.seerr_sending)
                            title.kind == "movie" -> stringResource(R.string.seerr_request_movie)
                            selectSeasons ->
                                pluralStringResource(R.plurals.seerr_request_seasons, count, count)
                            else -> stringResource(R.string.seerr_request_series)
                        }
                    Button(
                        onClick = { confirm = true },
                        enabled = !seerrState.previewBusy && (!selectSeasons || count > 0),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 51.dp),
                    ) {
                        Text(label)
                    }
                }
                if (seerrState.previewReady) SeerrMetadata(title, connection, viewModel)
            }
        }
    }

    if (confirm) {
        SeerrConfirmDialog(
            title = title,
            connection = connection,
            selectionLabel =
                if (title.kind == "tv") {
                    if (selectSeasons) selectedNames.joinToString(", ")
                    else stringResource(R.string.seerr_all_seasons)
                } else null,
            loadQuality = { viewModel.quality(connection, title) },
            onDismiss = { confirm = false },
            onConfirm = { quality ->
                confirm = false
                viewModel.submitPreviewRequest(quality)
            },
        )
    }
}

@Composable
private fun SeerrConfirmDialog(
    title: SeerrTitle,
    connection: SeerrConnection,
    selectionLabel: String?,
    loadQuality: suspend () -> SeerrQuality?,
    onDismiss: () -> Unit,
    onConfirm: (SeerrQualityChoice?) -> Unit,
) {
    var quality by remember { mutableStateOf<SeerrQuality?>(null) }
    var profile by remember { mutableStateOf<Int?>(null) }
    var qualityLoading by remember { mutableStateOf(true) }
    var qualityFailed by remember { mutableStateOf(false) }

    LaunchedEffect(connection, title) {
        try {
            quality = loadQuality()
        } catch (_: IOException) {
            qualityFailed = true
        } finally {
            qualityLoading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.seerr_confirm_title, title.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!selectionLabel.isNullOrBlank()) {
                    Text(selectionLabel)
                }
                Text(stringResource(R.string.seerr_confirm_message))
                when {
                    qualityLoading -> Text(stringResource(R.string.seerr_quality_loading))
                    qualityFailed -> Text(stringResource(R.string.seerr_quality_unavailable))
                    else -> quality?.let { SeerrQualityPicker(it, profile) { profile = it } }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        quality?.let { options ->
                            profile?.let { SeerrQualityChoice(options.serverId, it) }
                        },
                    )
                },
            ) {
                Text(stringResource(R.string.seerr_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.seerr_cancel))
            }
        },
    )
}
