package dev.jdtech.jellyfin.presentation.film.components

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.search.SearchState
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.presentation.seerr.SeerrArt
import dev.jdtech.jellyfin.presentation.seerr.SeerrDetails
import dev.jdtech.jellyfin.presentation.seerr.SeerrViewModel
import dev.jdtech.jellyfin.presentation.seerr.seerrMeta
import dev.jdtech.jellyfin.presentation.utils.GridCellsAdaptiveWithMinColumns
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

private enum class SearchSource {
    All,
    Library,
    Seerr,
}

@Composable
internal fun FilmSearchScreen(
    state: SearchState,
    onSearch: (String) -> Unit,
    onItemClick: (FindroidItem) -> Unit,
    onClose: () -> Unit,
    onViewRequests: () -> Unit,
) {
    val searchFocus = remember { FocusRequester() }
    var focusOnOpen by rememberSaveable { mutableStateOf(true) }
    val seerrViewModel: SeerrViewModel = hiltViewModel()
    val seerr by seerrViewModel.state.collectAsStateWithLifecycle()
    val textFieldState = rememberTextFieldState()
    val query by remember { derivedStateOf { textFieldState.text.toString().trim() } }
    var source by rememberSaveable { mutableStateOf(SearchSource.All) }
    val selected = seerr.selected
    val connection = seerr.connection
    val grid = rememberLazyGridState()

    var dispatchedLibraryQuery by remember { mutableStateOf(state.query) }
    val dispatchSearch: (Boolean) -> Unit =
        remember(query, dispatchedLibraryQuery, state.error, onSearch) {
            { retryErrors ->
                if (dispatchedLibraryQuery != query || (retryErrors && state.error)) {
                    dispatchedLibraryQuery = query
                    onSearch(query)
                }
                val latestSeerr = seerrViewModel.state.value
                if (
                    latestSeerr.connection != null &&
                        query.isNotEmpty() &&
                        (latestSeerr.query != query ||
                            (retryErrors && latestSeerr.error.isNotEmpty()))
                ) {
                    seerrViewModel.search(query)
                }
            }
        }

    LaunchedEffect(query, connection, selected?.key) {
        if (selected != null) return@LaunchedEffect
        if (query.isNotEmpty()) {
            delay(minOf(50L + query.length * 50L, 300L).milliseconds)
        }
        dispatchSearch(false)
    }
    var displayedQuery by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (displayedQuery != query) {
            displayedQuery = query
            grid.requestScrollToItem(0)
        }
    }

    fun selectSource(next: SearchSource) {
        if (source != next) {
            source = next
            grid.requestScrollToItem(0)
        }
    }

    if (selected != null && connection != null) {
        BackHandler { seerrViewModel.closeTitle() }
        Surface(
            Modifier.fillMaxSize()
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
                onViewRequests = {
                    seerrViewModel.closeDetails()
                    onViewRequests()
                },
            )
        }
        return
    }

    val dismissInput = dismissSearchInput()
    val ime = LocalSoftwareKeyboardController.current
    val submit: () -> Unit =
        remember(dispatchSearch, dismissInput) {
            {
                dispatchSearch(true)
                grid.requestScrollToItem(0)
                dismissInput()
            }
        }
    LaunchedEffect(Unit) {
        if (focusOnOpen) {
            searchFocus.requestFocus()
            ime?.show()
            focusOnOpen = false
        }
    }

    val libraryLoading = state.loading || state.query != query
    val libraryItems = if (libraryLoading || state.error) emptyList() else state.items
    val openLibraryItem: (FindroidItem) -> Unit =
        remember(dismissInput, onItemClick) {
            {
                dismissInput()
                onItemClick(it)
            }
        }
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = colors.surface) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 20.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = {
                            dismissInput()
                            onClose()
                        },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painterResource(CoreR.drawable.ic_arrow_left),
                            stringResource(R.string.unified_search_back),
                        )
                    }
                    Text(
                        stringResource(CoreR.string.search),
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                TextField(
                    state = textFieldState,
                    modifier =
                        Modifier.fillMaxWidth().focusRequester(searchFocus).onPreviewKeyEvent {
                            event ->
                            if (event.key != Key.Enter && event.key != Key.NumPadEnter) {
                                false
                            } else {
                                if (event.type == KeyEventType.KeyUp) submit()
                                true
                            }
                        },
                    placeholder = {
                        Text(stringResource(R.string.unified_search_placeholder), maxLines = 1)
                    },
                    leadingIcon = {
                        IconButton(
                            onClick = {
                                if (query.isNotEmpty()) submit()
                                else {
                                    searchFocus.requestFocus()
                                    ime?.show()
                                }
                            },
                        ) {
                            Icon(
                                painterResource(CoreR.drawable.ic_search),
                                stringResource(CoreR.string.search),
                            )
                        }
                    },
                    trailingIcon =
                        if (textFieldState.text.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = {
                                        textFieldState.clearText()
                                        searchFocus.requestFocus()
                                        ime?.show()
                                    },
                                ) {
                                    Icon(
                                        painterResource(CoreR.drawable.ic_x),
                                        stringResource(R.string.seerr_clear),
                                    )
                                }
                            }
                        } else null,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    onKeyboardAction = { submit() },
                    colors =
                        TextFieldDefaults.colors(
                            focusedContainerColor = colors.surfaceContainerHigh,
                            unfocusedContainerColor = colors.surfaceContainer,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                    shape = RoundedCornerShape(16.dp),
                )

                if (query.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(top = 6.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SearchSource.entries.forEach { option ->
                            FilterChip(
                                selected = source == option,
                                onClick = {
                                    selectSource(option)
                                    dismissInput()
                                },
                                label = {
                                    Text(
                                        stringResource(
                                            when (option) {
                                                SearchSource.All -> R.string.unified_source_all
                                                SearchSource.Library ->
                                                    R.string.unified_source_library
                                                SearchSource.Seerr -> R.string.unified_source_seerr
                                            },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }
            }

            if (query.isBlank()) {
                SearchStart()
            } else {
                LazyVerticalGrid(
                    columns = GridCellsAdaptiveWithMinColumns(minSize = 138.dp, minColumns = 2),
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().weight(1f),
                    state = grid,
                    contentPadding =
                        PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (source != SearchSource.Seerr) {
                        item(
                            key = "library_header",
                            contentType = "header",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            SearchSectionHeader(
                                R.string.unified_library,
                                CoreR.drawable.ic_library,
                                action =
                                    if (source == SearchSource.All && libraryItems.size > 5) {
                                        {
                                            TextButton(
                                                onClick = {
                                                    selectSource(SearchSource.Library)
                                                    dismissInput()
                                                },
                                            ) {
                                                Text(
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
                            item(
                                key = "library_notice",
                                contentType = "notice",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                when {
                                    libraryLoading ->
                                        SearchNotice(
                                            R.string.unified_searching_library,
                                            loading = true,
                                        )
                                    state.error ->
                                        SearchNotice(
                                            R.string.unified_library_retry,
                                            CoreR.drawable.ic_alert_circle,
                                            retry = { onSearch(query) },
                                        )
                                    else ->
                                        SearchNotice(
                                            R.string.unified_no_library,
                                            R.drawable.ic_search_empty,
                                        )
                                }
                            }
                        } else if (source == SearchSource.Library) {
                            items(
                                libraryItems,
                                key = { it.id },
                                contentType = { "library-item" },
                            ) { item ->
                                ItemCard(
                                    item,
                                    Direction.VERTICAL,
                                    onClick = { openLibraryItem(item) },
                                )
                            }
                        } else {
                            item(
                                key = "library_row",
                                contentType = "row",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(
                                        libraryItems.take(5),
                                        key = { it.id },
                                        contentType = { "library-item" },
                                    ) { item ->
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
                    }
                    if (source != SearchSource.Library) {
                        item(
                            key = "discover_header",
                            contentType = "header",
                            span = { GridItemSpan(maxLineSpan) },
                        ) {
                            SearchSectionHeader(R.string.unified_discover, CoreR.drawable.ic_globe)
                        }
                        val seerrLoading =
                            !seerr.ready ||
                                (connection != null && (seerr.query != query || seerr.busy))
                        if (
                            seerrLoading ||
                                connection == null ||
                                seerr.error.isNotEmpty() ||
                                seerr.titles.isEmpty()
                        ) {
                            item(
                                key = "seerr_notice",
                                contentType = "notice",
                                span = { GridItemSpan(maxLineSpan) },
                            ) {
                                when {
                                    seerrLoading ->
                                        SearchNotice(
                                            R.string.unified_searching_seerr,
                                            loading = true,
                                        )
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
                            items(
                                seerr.titles,
                                key = { Pair(it.kind, it.id) },
                                contentType = { "seerr-title" },
                            ) { title ->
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
}

@Composable
private fun SearchStart() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painterResource(CoreR.drawable.ic_search),
                null,
                Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(R.string.unified_search_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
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
            Text(
                stringResource(label),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
            if (retry != null)
                TextButton(onClick = retry) { Text(stringResource(R.string.unified_retry)) }
        }
    }
}
