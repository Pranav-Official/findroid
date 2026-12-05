package dev.jdtech.jellyfin.presentation.film

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyCollections
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.film.presentation.media.MediaAction
import dev.jdtech.jellyfin.film.presentation.media.MediaState
import dev.jdtech.jellyfin.film.presentation.media.MediaViewModel
import dev.jdtech.jellyfin.models.CuratedLibraryShelf
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.presentation.components.ErrorDialog
import dev.jdtech.jellyfin.presentation.film.components.Direction
import dev.jdtech.jellyfin.presentation.film.components.ErrorCard
import dev.jdtech.jellyfin.presentation.film.components.FavoritesCard
import dev.jdtech.jellyfin.presentation.film.components.ItemCard
import dev.jdtech.jellyfin.presentation.film.components.LibrarySortControls
import dev.jdtech.jellyfin.presentation.film.components.LibraryTile
import dev.jdtech.jellyfin.presentation.film.components.TitleSort
import dev.jdtech.jellyfin.presentation.film.components.sortLibraryTitles
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding

@Composable
fun MediaScreen(
    onItemClick: (FindroidItem) -> Unit,
    onFavoritesClick: () -> Unit,
    onSearchClick: () -> Unit,
    viewModel: MediaViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(true) { viewModel.loadData(explore = true) }

    MediaScreenLayout(
        state = state,
        onSearchClick = onSearchClick,
        onAction = { action ->
            when (action) {
                is MediaAction.OnItemClick -> onItemClick(action.item)
                is MediaAction.OnTitleClick -> onItemClick(action.item)
                is MediaAction.OnFavoritesClick -> onFavoritesClick()
                else -> Unit
            }
            viewModel.onAction(action)
        },
    )
}

@Composable
private fun MediaScreenLayout(
    state: MediaState,
    onAction: (MediaAction) -> Unit,
    onSearchClick: () -> Unit,
) {
    val safePadding = rememberSafePadding(handleStartInsets = false)

    val paddingStart = safePadding.start + MaterialTheme.spacings.default
    val paddingEnd = safePadding.end + MaterialTheme.spacings.default
    val paddingBottom = safePadding.bottom + MaterialTheme.spacings.default

    val contentPaddingTop by
        animateDpAsState(
            targetValue =
                if (state.error != null) {
                    safePadding.top + 144.dp
                } else {
                    safePadding.top + 88.dp
                },
            label = "content_padding",
        )

    var showErrorDialog by rememberSaveable { mutableStateOf(false) }
    var selectedTab by rememberSaveable { mutableStateOf("explore") }
    var expandedShelfId by rememberSaveable { mutableStateOf<String?>(null) }
    var shelfSort by rememberSaveable(expandedShelfId) { mutableStateOf(TitleSort.Library) }
    var descending by rememberSaveable(expandedShelfId) { mutableStateOf(false) }
    var shelfUnwatched by rememberSaveable(expandedShelfId) { mutableStateOf(false) }

    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass
    val minColumnSize =
        when {
            windowSizeClass.isWidthAtLeastBreakpoint(
                WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND,
            ) -> 320.dp
            windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND) ->
                240.dp
            else -> 160.dp
        }

    BackHandler(expandedShelfId != null) { expandedShelfId = null }
    val exploreScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    val allTitlesLabel = stringResource(R.string.explore_all_titles)
    val activeShelf =
        remember(state.curatedShelves, expandedShelfId, allTitlesLabel) {
            if (expandedShelfId == "all-titles") {
                state.curatedShelves
                    .firstOrNull { it.id == "recent" }
                    ?.copy(id = "all-titles", title = allTitlesLabel)
            } else {
                state.curatedShelves.firstOrNull { it.id == expandedShelfId }
            }
        }

    Box(modifier = Modifier.fillMaxSize()) {
        if (activeShelf != null) {
            val displayItems =
                remember(activeShelf, shelfSort, shelfUnwatched, descending) {
                    sortLibraryTitles(activeShelf.allItems, shelfSort, descending, shelfUnwatched)
                }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 112.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = paddingStart,
                        top = contentPaddingTop,
                        end = paddingEnd,
                        bottom = paddingBottom,
                    ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(
                        key = "shelf_header",
                        contentType = "header",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                TextButton(onClick = { expandedShelfId = null }) {
                                    Icon(
                                        painter = painterResource(CoreR.drawable.ic_arrow_left),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        stringResource(R.string.explore_back),
                                        modifier = Modifier.padding(start = 4.dp),
                                    )
                                }
                            Text(
                                text = activeShelf.title,
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            CountPill(displayItems.size)
                        }
                        LibrarySortControls(
                            sort = shelfSort,
                            descending = descending,
                            unwatched = shelfUnwatched,
                            changeSort = {
                                shelfSort = it
                                descending = it == TitleSort.Year || it == TitleSort.Rating
                            },
                            changeDirection = { descending = !descending },
                            changeUnwatched = { shelfUnwatched = !shelfUnwatched },
                        )
                    }
                }
                if (displayItems.isEmpty())
                    item(
                        key = "explore_no_matching",
                        contentType = "notice",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        Text(stringResource(R.string.explore_no_matching))
                    }
                items(displayItems, key = { it.id }, contentType = { "title" }) { item ->
                    ItemCard(
                        item = item,
                        direction = Direction.VERTICAL,
                        onClick = { onAction(MediaAction.OnTitleClick(it)) },
                    )
                }
            }
        } else if (selectedTab == "explore" && state.curatedShelves.isNotEmpty()) {
            LazyColumn(
                state = exploreScroll,
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        top = contentPaddingTop,
                        bottom = paddingBottom,
                    ),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item(key = "library_header", contentType = "header") {
                    Column(
                        modifier = Modifier.padding(start = paddingStart, end = paddingEnd),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            stringResource(R.string.studio_libraries),
                            style = MaterialTheme.typography.headlineLarge,
                        )
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = true,
                                onClick = { selectedTab = "explore" },
                                label = { Text(stringResource(R.string.explore_tab)) },
                            )
                            if (state.curatedShelves.any { it.id == "recent" })
                                FilterChip(
                                    selected = false,
                                    onClick = { expandedShelfId = "all-titles" },
                                    label = { Text(allTitlesLabel) },
                                )
                            FilterChip(
                                selected = false,
                                onClick = { selectedTab = "libraries" },
                                label = { Text(stringResource(R.string.explore_folders)) },
                            )
                            FilterChip(
                                selected = false,
                                onClick = { onAction(MediaAction.OnFavoritesClick) },
                                label = { Text(stringResource(R.string.explore_favorites)) },
                            )
                        }
                    }
                }
                items(state.curatedShelves, key = { it.id }, contentType = { "shelf" }) { shelf ->
                    CuratedShelfRow(
                        shelf = shelf,
                        paddingStart = paddingStart,
                        paddingEnd = paddingEnd,
                        onItemClick = { onAction(MediaAction.OnTitleClick(it)) },
                        onSeeAll = { expandedShelfId = shelf.id },
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = minColumnSize),
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = paddingStart,
                        top = contentPaddingTop,
                        end = paddingEnd,
                        bottom = paddingBottom,
                    ),
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
            ) {
                item(
                    key = "libraries_header",
                    contentType = "header",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.studio_libraries),
                            style = MaterialTheme.typography.headlineLarge,
                        )
                        if (state.curatedShelves.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = false,
                                    onClick = { selectedTab = "explore" },
                                    label = { Text(stringResource(R.string.explore_tab)) },
                                )
                                FilterChip(
                                    selected = true,
                                    onClick = { selectedTab = "libraries" },
                                    label = { Text(stringResource(R.string.explore_folders)) },
                                )
                            }
                        }
                    }
                }
                item(
                    key = "libraries_favorites",
                    contentType = "favorites",
                    span = { GridItemSpan(maxLineSpan) },
                ) {
                    FavoritesCard(onClick = { onAction(MediaAction.OnFavoritesClick) })
                }
                items(state.libraries, key = { it.id }, contentType = { "library" }) { library ->
                    LibraryTile(
                        library = library,
                        onClick = { onAction(MediaAction.OnItemClick(library)) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }

        if (state.error != null) {
            ErrorCard(
                onShowStacktrace = { showErrorDialog = true },
                onRetryClick = { onAction(MediaAction.OnRetryClick) },
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(
                            start = paddingStart,
                            top = safePadding.top + 80.dp,
                            end = paddingEnd,
                        ),
            )
            if (showErrorDialog) {
                ErrorDialog(
                    exception = state.error!!,
                    onDismissRequest = { showErrorDialog = false },
                )
            }
        }
        Surface(
            onClick = onSearchClick,
            modifier =
                Modifier.fillMaxWidth()
                    .padding(
                        start = paddingStart,
                        end = paddingEnd,
                        top = safePadding.top + 12.dp,
                    ),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(painterResource(CoreR.drawable.ic_search), null)
                Text(
                    stringResource(FilmR.string.search_placeholder),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CuratedShelfRow(
    shelf: CuratedLibraryShelf,
    paddingStart: androidx.compose.ui.unit.Dp,
    paddingEnd: androidx.compose.ui.unit.Dp,
    onItemClick: (FindroidItem) -> Unit,
    onSeeAll: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = paddingStart, end = paddingEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = shelf.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CountPill(shelf.total)
                }
                if (shelf.subtitle.isNotBlank()) {
                    Text(
                        text = shelf.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            TextButton(onClick = onSeeAll) { Text(stringResource(R.string.explore_see_all)) }
        }
        LazyRow(
            contentPadding = PaddingValues(start = paddingStart, end = paddingEnd),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(shelf.items, key = { Pair(shelf.id, it.id) }, contentType = { "title" }) { item ->
                ItemCard(
                    item = item,
                    direction = Direction.VERTICAL,
                    onClick = onItemClick,
                )
            }
        }
    }
}

@Composable
private fun CountPill(count: Int) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@PreviewScreenSizes
@Composable
private fun MediaScreenLayoutPreview() {
    FindroidTheme {
        MediaScreenLayout(
            state = MediaState(libraries = dummyCollections),
            onAction = {},
            onSearchClick = {},
        )
    }
}
