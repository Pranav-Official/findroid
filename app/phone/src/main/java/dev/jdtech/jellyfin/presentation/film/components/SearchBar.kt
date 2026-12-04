package dev.jdtech.jellyfin.presentation.film.components

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.film.presentation.search.SearchAction
import dev.jdtech.jellyfin.film.presentation.search.SearchState
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.presentation.seerr.SeerrArt
import dev.jdtech.jellyfin.presentation.seerr.SeerrDetails
import dev.jdtech.jellyfin.presentation.seerr.SeerrViewModel
import dev.jdtech.jellyfin.presentation.seerr.seerrMeta
import dev.jdtech.jellyfin.presentation.utils.GridCellsAdaptiveWithMinColumns
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
fun FilmSearchBar(
    state: SearchState,
    searchBarState: SearchBarState,
    onAction: (SearchAction) -> Unit,
    modifier: Modifier = Modifier,
    paddingStart: Dp = 0.dp,
    paddingEnd: Dp = 0.dp,
) {
    val scope = rememberCoroutineScope()
    val ime = LocalSoftwareKeyboardController.current
    val seerrViewModel: SeerrViewModel = hiltViewModel()
    val seerr by seerrViewModel.state.collectAsStateWithLifecycle()
    var showAll by remember { mutableStateOf(false) }
    val textFieldState = rememberTextFieldState()

    // The search bar expansion is owned by [searchBarState]; this is only used for the
    // collapsed bar's padding animation and the leading icon.
    val expanded = searchBarState.targetValue == SearchBarValue.Expanded
    LaunchedEffect(seerr.connection, expanded) {
        val query = textFieldState.text.toString().trim()
        if (expanded && seerr.connection != null && query.isNotEmpty() && seerr.query != query) {
            seerrViewModel.search(query)
        }
    }

    val searchBarPaddingStart by
        animateDpAsState(
            targetValue = if (expanded) 0.dp else paddingStart,
            label = "search_bar_padding_start",
        )

    val searchBarPaddingEnd by
        animateDpAsState(
            targetValue = if (expanded) 0.dp else paddingEnd,
            label = "search_bar_padding_end",
        )

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }
            .collectLatest { query ->
                showAll = false
                if (query.isNotBlank()) {
                    // Debounce scales with input length. Max debounce of 300ms.
                    delay(minOf(50L + (query.count() * 50L), 300L).milliseconds)
                }
                onAction(SearchAction.Search(query.trim()))
                if (query.isNotBlank()) seerrViewModel.search(query.trim())
            }
    }

    val inputField: @Composable () -> Unit = {
        SearchBarDefaults.InputField(
            textFieldState = textFieldState,
            searchBarState = searchBarState,
            onSearch = { ime?.hide() },
            placeholder = {
                Text(
                    text = stringResource(FilmR.string.search_placeholder),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                )
            },
            leadingIcon = {
                AnimatedContent(targetState = expanded, label = "search_to_back") { targetExpanded
                    ->
                    if (targetExpanded) {
                        IconButton(
                            onClick = { scope.launch { searchBarState.animateToCollapsed() } },
                        ) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_arrow_left),
                                contentDescription = stringResource(R.string.unified_search_back),
                            )
                        }
                    } else {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_search),
                            contentDescription = null,
                        )
                    }
                }
            },
            trailingIcon = {
                if (textFieldState.text.isNotEmpty()) {
                    IconButton(onClick = { textFieldState.clearText() }) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_x),
                            contentDescription = stringResource(R.string.seerr_clear),
                        )
                    }
                }
            },
        )
    }

    SearchBar(
        state = searchBarState,
        inputField = inputField,
        modifier =
            modifier
                .zIndex(1f) // Render the search bar above other content
                .windowInsetsPadding(SearchBarDefaults.windowInsets)
                .padding(start = searchBarPaddingStart, end = searchBarPaddingEnd),
    )

    ExpandedFullScreenSearchBar(state = searchBarState, inputField = inputField) {
        val selected = seerr.selected
        val connection = seerr.connection
        val query = textFieldState.text.toString().trim()
        val grid = rememberLazyGridState()
        BackHandler(selected != null || showAll) {
            if (selected != null) seerrViewModel.closeTitle() else showAll = false
        }
        if (selected != null && connection != null) {
            SeerrDetails(selected, seerr, connection, seerrViewModel)
            return@ExpandedFullScreenSearchBar
        }

        val libraryLoading = state.loading || state.query != query
        val libraryItems = if (libraryLoading || state.error) emptyList() else state.items
        val openLibraryItem: (FindroidItem) -> Unit = {
            ime?.hide()
            onAction(SearchAction.OnItemClick(it))
        }
        LaunchedEffect(query, showAll) { grid.requestScrollToItem(0) }

        LazyVerticalGrid(
            columns = GridCellsAdaptiveWithMinColumns(minSize = 138.dp, minColumns = 2),
            modifier = Modifier.fillMaxSize(),
            state = grid,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (query.isBlank()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SearchNotice(
                        R.string.unified_search_idle,
                        CoreR.drawable.ic_search,
                        detail = R.string.unified_search_intro,
                    )
                }
            } else {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    SearchSectionHeader(
                        R.string.unified_library,
                        CoreR.drawable.ic_library,
                        action =
                            if (libraryItems.size > 5) {
                                {
                                    TextButton(
                                        onClick = {
                                            showAll = !showAll
                                            ime?.hide()
                                        },
                                    ) {
                                        Text(
                                            if (showAll) stringResource(R.string.unified_show_fewer)
                                            else
                                                stringResource(
                                                    R.string.unified_see_all,
                                                    libraryItems.size,
                                                ),
                                        )
                                    }
                                }
                            } else null,
                    )
                }
                if (libraryItems.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        when {
                            libraryLoading ->
                                SearchNotice(R.string.unified_searching_library, loading = true)
                            state.error ->
                                SearchNotice(
                                    R.string.unified_library_retry,
                                    CoreR.drawable.ic_alert_circle,
                                    retry = { onAction(SearchAction.Search(query)) },
                                )
                            else ->
                                SearchNotice(
                                    R.string.unified_no_library,
                                    R.drawable.ic_search_empty,
                                )
                        }
                    }
                } else if (showAll) {
                    items(libraryItems, key = { "library-" + it.id }) { item ->
                        ItemCard(item, Direction.VERTICAL, onClick = { openLibraryItem(item) })
                    }
                } else {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(libraryItems.take(5), key = { it.id }) { item ->
                                ItemCard(
                                    item,
                                    Direction.VERTICAL,
                                    onClick = { openLibraryItem(item) },
                                    modifier = Modifier.width(108.dp),
                                )
                            }
                        }
                    }
                }
                if (!showAll) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            HorizontalDivider(Modifier.padding(top = 8.dp))
                            SearchSectionHeader(R.string.unified_discover, CoreR.drawable.ic_globe)
                        }
                    }
                    val seerrLoading =
                        !seerr.ready || (connection != null && (seerr.query != query || seerr.busy))
                    if (
                        seerrLoading ||
                            connection == null ||
                            seerr.error.isNotEmpty() ||
                            seerr.titles.isEmpty()
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            when {
                                seerrLoading ->
                                    SearchNotice(R.string.unified_searching_seerr, loading = true)
                                connection == null ->
                                    SearchNotice(
                                        R.string.unified_connect_seerr,
                                        CoreR.drawable.ic_server_off,
                                    )
                                seerr.error.isNotEmpty() ->
                                    SearchNotice(
                                        R.string.unified_seerr_retry,
                                        CoreR.drawable.ic_alert_circle,
                                        retry = { seerrViewModel.search(query) },
                                    )
                                else ->
                                    SearchNotice(
                                        R.string.unified_no_seerr,
                                        R.drawable.ic_search_empty,
                                    )
                            }
                        }
                    } else {
                        items(seerr.titles, key = { "seerr-" + it.key }) { title ->
                            Column(
                                Modifier.clip(RoundedCornerShape(12.dp)).clickable {
                                    ime?.hide()
                                    seerrViewModel.open(title)
                                },
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SeerrArt(
                                    title.poster,
                                    Modifier.fillMaxWidth()
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(12.dp)),
                                )
                                Text(
                                    title.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    seerrMeta(title),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionHeader(
    label: Int,
    @DrawableRes icon: Int,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon),
            null,
            Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(label),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        action?.invoke()
    }
}

@Composable
private fun SearchNotice(
    label: Int,
    @DrawableRes icon: Int = CoreR.drawable.ic_search,
    detail: Int? = null,
    loading: Boolean = false,
    retry: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(12.dp), color = colors.surfaceContainerLow) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (loading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    painterResource(icon),
                    null,
                    Modifier.size(18.dp),
                    tint = if (retry != null) colors.error else colors.onSurfaceVariant,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(label),
                    style =
                        if (detail != null) MaterialTheme.typography.titleMedium
                        else MaterialTheme.typography.bodyMedium,
                    color = if (detail != null) colors.onSurface else colors.onSurfaceVariant,
                )
                if (detail != null) {
                    Text(
                        stringResource(detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (retry != null)
                TextButton(onClick = retry) { Text(stringResource(R.string.unified_retry)) }
        }
    }
}
