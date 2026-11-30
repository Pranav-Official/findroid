package dev.jdtech.jellyfin.presentation.film

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.PlayerActivity
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeSection
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeSuggestions
import dev.jdtech.jellyfin.core.presentation.dummy.dummyHomeView
import dev.jdtech.jellyfin.core.presentation.dummy.dummyServer
import dev.jdtech.jellyfin.film.presentation.home.HomeAction
import dev.jdtech.jellyfin.film.presentation.home.HomeRow
import dev.jdtech.jellyfin.film.presentation.home.HomeState
import dev.jdtech.jellyfin.film.presentation.home.HomeViewModel
import dev.jdtech.jellyfin.film.presentation.home.PersonalHomeState
import dev.jdtech.jellyfin.film.presentation.home.PersonalHomeViewModel
import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.presentation.components.ErrorDialog
import dev.jdtech.jellyfin.presentation.film.components.HomeCarousel
import dev.jdtech.jellyfin.presentation.film.components.HomeHeader
import dev.jdtech.jellyfin.presentation.film.components.HomeLayoutDialog
import dev.jdtech.jellyfin.presentation.film.components.HomeSection
import dev.jdtech.jellyfin.presentation.film.components.HomeView
import dev.jdtech.jellyfin.presentation.film.components.ResumeCard
import dev.jdtech.jellyfin.presentation.film.components.ServerSelectionBottomSheet
import dev.jdtech.jellyfin.presentation.film.components.watchLaterSection
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemKind

@Composable
fun HomeScreen(
    onLibraryClick: (library: FindroidCollection) -> Unit,
    onSearchClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onManageServers: () -> Unit,
    onItemClick: (item: FindroidItem) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
    personalViewModel: PersonalHomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    val personal by personalViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.loadData() }

    var watchLater by remember(personal.profile) { mutableStateOf<List<FindroidItem>>(emptyList()) }
    var watchLaterError by remember(personal.profile) { mutableStateOf(false) }
    LaunchedEffect(personal.profile, personal.watchLater, state.isLoading) {
        if (state.isLoading) return@LaunchedEffect
        watchLaterError = false
        if (personal.watchLater.isEmpty()) {
            watchLater = emptyList()
        } else {
            try {
                watchLater = viewModel.loadWatchLater(personal.watchLater)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                watchLaterError = true
            }
        }
    }

    HomeScreenLayout(
        state = state,
        personal = personal,
        watchLater = watchLater.filter { it.id in personal.watchLater },
        watchLaterError = watchLaterError,
        onSaveRows = personalViewModel::saveRows,
        onAction = { action ->
            when (action) {
                is HomeAction.OnResumeClick -> {
                    val kind =
                        if (action.item is FindroidMovie) BaseItemKind.MOVIE
                        else BaseItemKind.EPISODE
                    context.startActivity(
                        Intent(context, PlayerActivity::class.java).apply {
                            putExtra("itemId", action.item.id.toString())
                            putExtra("itemKind", kind.serialName)
                            putExtra("startFromBeginning", false)
                        },
                    )
                }
                is HomeAction.OnItemClick -> onItemClick(action.item)
                is HomeAction.OnLibraryClick -> onLibraryClick(action.library)
                is HomeAction.OnSearchClick -> onSearchClick()
                is HomeAction.OnSettingsClick -> onSettingsClick()
                is HomeAction.OnManageServers -> onManageServers()
                else -> Unit
            }
            viewModel.onAction(action)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreenLayout(
    state: HomeState,
    onAction: (HomeAction) -> Unit,
    personal: PersonalHomeState = PersonalHomeState(),
    watchLater: List<FindroidItem> = emptyList(),
    watchLaterError: Boolean = false,
    onSaveRows: (String, List<HomeRow>) -> Unit = { _, _ -> },
) {
    val scope = rememberCoroutineScope()
    val safePadding = rememberSafePadding(handleStartInsets = false)

    val paddingStart = safePadding.start + MaterialTheme.spacings.default
    val paddingTop = safePadding.top + MaterialTheme.spacings.small
    val paddingEnd = safePadding.end + MaterialTheme.spacings.default
    val paddingBottom = safePadding.bottom + MaterialTheme.spacings.default

    val itemsPadding = PaddingValues(start = paddingStart, end = paddingEnd)

    val contentPaddingTop = safePadding.top + 88.dp

    var editHome by rememberSaveable(personal.profile) { mutableStateOf(false) }
    var showErrorDialog by rememberSaveable { mutableStateOf(false) }
    val showServerSelectionSheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    var showServerSelectionBottomSheet by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().semantics { isTraversalGroup = true }) {
        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = { onAction(HomeAction.OnRetryClick) },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().semantics { traversalIndex = 1f },
                contentPadding = PaddingValues(top = contentPaddingTop, bottom = paddingBottom),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            ) {
                val resume = state.resumeSection?.homeSection?.items?.firstOrNull()
                if (resume != null) {
                    item(key = "resume") {
                        ResumeCard(resume, Modifier.padding(itemsPadding)) {
                            onAction(HomeAction.OnResumeClick(resume))
                        }
                    }
                }
                if (personal.profile != null) {
                    item(key = "edit_home") {
                        TextButton(
                            onClick = { editHome = true },
                            modifier = Modifier.padding(itemsPadding),
                        ) {
                            Text(stringResource(R.string.customize_home))
                        }
                    }
                }
                state.suggestionsSection?.let { section ->
                    item(key = section.id) { HomeCarousel(section.items, itemsPadding, onAction) }
                }
                for (row in personal.rows) {
                    if (row == HomeRow.RECENTLY_ADDED) {
                        items(state.views, key = { it.id }) { view ->
                            HomeView(
                                view,
                                itemsPadding,
                                onAction,
                                modifier = Modifier.animateItem(),
                            )
                        }
                        continue
                    }
                    val section =
                        when (row) {
                            HomeRow.CONTINUE_WATCHING -> state.resumeSection?.homeSection
                            HomeRow.NEXT_UP -> state.nextUpSection?.homeSection
                            HomeRow.WATCH_LATER ->
                                watchLater.takeIf { it.isNotEmpty() }?.let(::watchLaterSection)
                            HomeRow.RECENTLY_ADDED -> null
                        }
                    if (section != null) {
                        item(key = section.id) {
                            HomeSection(
                                section,
                                itemsPadding,
                                onAction,
                                modifier = Modifier.animateItem(),
                            )
                        }
                    } else if (row == HomeRow.WATCH_LATER && watchLaterError) {
                        item(key = "watch_later_error") {
                            Text(
                                stringResource(R.string.watch_later_load_error),
                                Modifier.padding(itemsPadding),
                            )
                        }
                    }
                }
            }
        }

        if (state.error != null && showErrorDialog) {
            ErrorDialog(exception = state.error!!, onDismissRequest = { showErrorDialog = false })
        }
    }

    HomeHeader(
        serverName = state.server?.name ?: "",
        isLoading = state.isLoading,
        isError = state.error != null,
        onServerClick = { showServerSelectionBottomSheet = true },
        onErrorClick = { showErrorDialog = true },
        onRetryClick = { onAction(HomeAction.OnRetryClick) },
        onSearchClick = { onAction(HomeAction.OnSearchClick) },
        onUserClick = { onAction(HomeAction.OnSettingsClick) },
        modifier = Modifier.padding(start = paddingStart, top = paddingTop, end = paddingEnd),
    )

    val profile = personal.profile
    if (editHome && profile != null) {
        HomeLayoutDialog(personal.rows, { editHome = false }) { rows ->
            onSaveRows(profile, rows)
            editHome = false
        }
    }

    if (showServerSelectionBottomSheet) {
        ServerSelectionBottomSheet(
            currentServerId = state.server?.id ?: "",
            onUpdate = {
                onAction(HomeAction.OnRetryClick)
                scope
                    .launch { showServerSelectionSheetState.hide() }
                    .invokeOnCompletion {
                        if (!showServerSelectionSheetState.isVisible) {
                            showServerSelectionBottomSheet = false
                        }
                    }
            },
            onManage = {
                onAction(HomeAction.OnManageServers)
                scope.launch { showServerSelectionSheetState.hide() }
            },
            onDismissRequest = { showServerSelectionBottomSheet = false },
            sheetState = showServerSelectionSheetState,
        )
    }
}

@PreviewScreenSizes
@Composable
private fun HomeScreenLayoutPreview() {
    FindroidTheme {
        HomeScreenLayout(
            state =
                HomeState(
                    server = dummyServer,
                    suggestionsSection = dummyHomeSuggestions,
                    resumeSection = dummyHomeSection,
                    views = listOf(dummyHomeView),
                    error = Exception("Failed to load data"),
                ),
            onAction = {},
        )
    }
}
