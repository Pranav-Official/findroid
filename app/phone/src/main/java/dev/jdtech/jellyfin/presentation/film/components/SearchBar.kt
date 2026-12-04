package dev.jdtech.jellyfin.presentation.film.components

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExpandedFullScreenSearchBar
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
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
import kotlinx.coroutines.launch

@Composable
fun FilmSearchBar(
    state: SearchState,
    searchBarState: SearchBarState,
    onAction: (SearchAction) -> Unit,
    modifier: Modifier = Modifier,
    paddingStart: Dp = 0.dp,
    paddingEnd: Dp = 0.dp,
    onClose: (() -> Unit)? = null,
    onViewRequests: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val searchFocus = remember { FocusRequester() }
    var focusOnOpen by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(searchBarState.targetValue) {
        if (searchBarState.targetValue == SearchBarValue.Collapsed) focusOnOpen = true
    }
    if (onClose != null) {
        LaunchedEffect(searchBarState.currentValue) {
            if (searchBarState.currentValue == SearchBarValue.Collapsed) onClose()
        }
    }
    val seerrViewModel: SeerrViewModel = hiltViewModel()
    val seerr by seerrViewModel.state.collectAsStateWithLifecycle()
    val textFieldState = rememberTextFieldState()
    val query = textFieldState.text.toString().trim()
    var showAll by rememberSaveable(query) { mutableStateOf(false) }
    val selected = seerr.selected
    val connection = seerr.connection
    val grid = rememberLazyGridState()
    val expanded = searchBarState.targetValue == SearchBarValue.Expanded

    var dispatchedLibraryQuery by remember { mutableStateOf(state.query) }
    fun dispatchSearch(retryErrors: Boolean = false) {
        if (dispatchedLibraryQuery != query || (retryErrors && state.error)) {
            dispatchedLibraryQuery = query
            onAction(SearchAction.Search(query))
        }
        val latestSeerr = seerrViewModel.state.value
        if (
            latestSeerr.connection != null &&
                query.isNotEmpty() &&
                (latestSeerr.query != query || (retryErrors && latestSeerr.error.isNotEmpty()))
        ) {
            seerrViewModel.search(query)
        }
    }

    LaunchedEffect(query, expanded, connection, selected?.key) {
        if (!expanded || selected != null) return@LaunchedEffect
        if (query.isNotEmpty()) {
            delay(minOf(50L + query.length * 50L, 300L).milliseconds)
        }
        dispatchSearch()
    }
    var displayedQuery by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (displayedQuery != query) {
            displayedQuery = query
            grid.requestScrollToItem(0)
        }
    }

    fun setLibraryExpanded(expanded: Boolean) {
        showAll = expanded
        grid.requestScrollToItem(0)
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

    if (selected != null && connection != null) {
        BackHandler { seerrViewModel.closeTitle() }
        Surface(
            modifier
                .fillMaxSize()
                .zIndex(1f)
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top +
                            WindowInsetsSides.Horizontal +
                            WindowInsetsSides.Bottom,
                    ),
                ),
        ) {
            SeerrDetails(
                selected,
                seerr,
                connection,
                seerrViewModel,
                onViewRequests?.let { openRequests ->
                    {
                        seerrViewModel.closeTitle()
                        openRequests()
                    }
                },
            )
        }
        return
    }

    if (onClose == null) {
        SearchBar(
            state = searchBarState,
            inputField = {
                SearchBarDefaults.InputField(
                    textFieldState = textFieldState,
                    searchBarState = searchBarState,
                    onSearch = { dispatchSearch(retryErrors = true) },
                    placeholder = { Text(stringResource(FilmR.string.search_placeholder)) },
                    leadingIcon = { Icon(painterResource(CoreR.drawable.ic_search), null) },
                )
            },
            modifier =
                modifier
                    .zIndex(1f)
                    .windowInsetsPadding(SearchBarDefaults.windowInsets)
                    .padding(start = searchBarPaddingStart, end = searchBarPaddingEnd),
        )
    }

    ExpandedFullScreenSearchBar(
        state = searchBarState,
        inputField = {
            val dismissInput = dismissSearchInput()
            val submit = {
                dispatchSearch(retryErrors = true)
                grid.requestScrollToItem(0)
                dismissInput()
            }
            OutlinedTextField(
                state = textFieldState,
                modifier =
                    Modifier.fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .focusRequester(searchFocus)
                        .onPreviewKeyEvent { event ->
                            if (event.key != Key.Enter && event.key != Key.NumPadEnter) {
                                false
                            } else {
                                if (event.type == KeyEventType.KeyUp) submit()
                                true
                            }
                        },
                placeholder = {
                    Text(
                        stringResource(FilmR.string.search_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    IconButton(
                        onClick = {
                            dismissInput()
                            if (onClose != null) onClose()
                            else scope.launch { searchBarState.animateToCollapsed() }
                        },
                    ) {
                        Icon(
                            painterResource(CoreR.drawable.ic_arrow_left),
                            stringResource(R.string.unified_search_back),
                        )
                    }
                },
                trailingIcon = {
                    if (textFieldState.text.isNotEmpty()) {
                        Row {
                            IconButton(
                                onClick = {
                                    textFieldState.clearText()
                                    searchFocus.requestFocus()
                                },
                            ) {
                                Icon(
                                    painterResource(CoreR.drawable.ic_x),
                                    stringResource(R.string.seerr_clear),
                                )
                            }
                            IconButton(onClick = submit, enabled = query.isNotEmpty()) {
                                Icon(
                                    painterResource(CoreR.drawable.ic_search),
                                    stringResource(CoreR.string.search),
                                )
                            }
                        }
                    }
                },
                shape = RoundedCornerShape(16.dp),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { submit() },
            )
        },
    ) {
        val dismissInput = dismissSearchInput()
        val ime = LocalSoftwareKeyboardController.current
        if (focusOnOpen) {
            LaunchedEffect(Unit) {
                searchFocus.requestFocus()
                ime?.show()
                focusOnOpen = false
            }
        }
        BackHandler(showAll) { setLibraryExpanded(false) }

        val libraryLoading = state.loading || state.query != query
        val libraryItems = if (libraryLoading || state.error) emptyList() else state.items
        val openLibraryItem: (FindroidItem) -> Unit = {
            dismissInput()
            onAction(SearchAction.OnItemClick(it))
        }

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
                                            setLibraryExpanded(!showAll)
                                            dismissInput()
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
                                    dismissInput()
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
private fun dismissSearchInput(): () -> Unit {
    val input = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    return {
        input?.hide()
        focus.clearFocus()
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
