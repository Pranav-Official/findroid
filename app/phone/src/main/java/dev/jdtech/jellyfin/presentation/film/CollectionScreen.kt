package dev.jdtech.jellyfin.presentation.film

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovies
import dev.jdtech.jellyfin.film.presentation.collection.CollectionAction
import dev.jdtech.jellyfin.film.presentation.collection.CollectionState
import dev.jdtech.jellyfin.film.presentation.collection.CollectionViewModel
import dev.jdtech.jellyfin.models.CollectionSection
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.film.components.CollectionGrid
import dev.jdtech.jellyfin.presentation.film.components.LibrarySortControls
import dev.jdtech.jellyfin.presentation.film.components.RotatingArtwork
import dev.jdtech.jellyfin.presentation.film.components.TitleSort
import dev.jdtech.jellyfin.presentation.film.components.sortLibraryTitles
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import java.util.UUID

@Composable
fun CollectionScreen(
    collectionId: UUID,
    collectionName: String,
    onItemClick: (item: FindroidItem) -> Unit,
    navigateBack: () -> Unit,
    viewModel: CollectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(true) { viewModel.loadItems(collectionId) }

    CollectionScreenLayout(
        collectionName = collectionName,
        showSortControls = true,
        state = state,
        onAction = { action ->
            when (action) {
                is CollectionAction.OnItemClick -> onItemClick(action.item)
                is CollectionAction.OnBackClick -> navigateBack()
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreenLayout(
    collectionName: String,
    state: CollectionState,
    onAction: (CollectionAction) -> Unit,
    showSortControls: Boolean = false,
) {
    var sort by rememberSaveable { mutableStateOf(TitleSort.Year) }
    var descending by rememberSaveable { mutableStateOf(false) }
    var unwatched by rememberSaveable { mutableStateOf(false) }
    val sections =
        remember(state.sections, showSortControls, sort, descending, unwatched) {
            if (!showSortControls) state.sections
            else
                state.sections
                    .map { section ->
                        section.copy(
                            items = sortLibraryTitles(section.items, sort, descending, unwatched),
                        )
                    }
                    .filter { it.items.isNotEmpty() }
        }
    val backdrops =
        remember(state.sections, showSortControls) {
            if (!showSortControls) emptyList()
            else
                state.sections
                    .asSequence()
                    .flatMap { it.items.asSequence() }
                    .mapNotNull {
                        it.images.backdrop ?: it.images.showBackdrop ?: it.images.primary
                    }
                    .distinct()
                    .take(8)
                    .toList()
        }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier =
            Modifier.fillMaxSize()
                .recalculateWindowInsets()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(collectionName) },
                navigationIcon = {
                    IconButton(onClick = { onAction(CollectionAction.OnBackClick) }) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_arrow_left),
                            contentDescription = null,
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
                scrollBehavior = scrollBehavior,
            )
        },
        contentWindowInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout),
    ) { innerPadding ->
        if (showSortControls && state.sections.isNotEmpty()) {
            Column(Modifier.padding(innerPadding)) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    LibrarySortControls(
                        sort = sort,
                        descending = descending,
                        unwatched = unwatched,
                        changeSort = {
                            sort = it
                            descending = it == TitleSort.Rating
                        },
                        changeDirection = { descending = !descending },
                        changeUnwatched = { unwatched = !unwatched },
                    )
                    if (sections.isEmpty()) Text(stringResource(R.string.explore_no_matching))
                }
                CollectionGrid(
                    sections = sections,
                    innerPadding = androidx.compose.foundation.layout.PaddingValues(),
                    header =
                        if (backdrops.isEmpty()) null
                        else
                            ({
                                RotatingArtwork(
                                    backdrops,
                                    Modifier.fillMaxWidth()
                                        .aspectRatio(2.35f)
                                        .clip(MaterialTheme.shapes.medium),
                                )
                            }),
                    onAction = onAction,
                )
            }
        } else {
            CollectionGrid(sections = sections, innerPadding = innerPadding, onAction = onAction)
        }
    }
}

@PreviewScreenSizes
@Composable
private fun CollectionScreenLayoutPreview() {
    FindroidTheme {
        CollectionScreenLayout(
            collectionName = "Marvel",
            state =
                CollectionState(
                    sections =
                        listOf(
                            CollectionSection(
                                id = 0,
                                name = UiText.StringResource(CoreR.string.movies_label),
                                items = dummyMovies,
                            ),
                        ),
                ),
            onAction = {},
        )
    }
}
