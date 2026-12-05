package dev.jdtech.jellyfin.presentation.film

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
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
import dev.jdtech.jellyfin.models.HomeSection as HomeShelf
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.components.ErrorDialog
import dev.jdtech.jellyfin.presentation.film.components.Direction
import dev.jdtech.jellyfin.presentation.film.components.ErrorCard
import dev.jdtech.jellyfin.presentation.film.components.HomeFeatureCarousel
import dev.jdtech.jellyfin.presentation.film.components.HomeHeader
import dev.jdtech.jellyfin.presentation.film.components.HomeLayoutDialog
import dev.jdtech.jellyfin.presentation.film.components.HomeSection
import dev.jdtech.jellyfin.presentation.film.components.HomeView
import dev.jdtech.jellyfin.presentation.film.components.ServerSelectionBottomSheet
import dev.jdtech.jellyfin.presentation.film.components.watchLaterSection
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.BaseItemKind

@Composable
fun HomeScreen(
    onLibraryClick: (library: FindroidCollection) -> Unit,
    onSearchClick: () -> Unit,
    onBrowseClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onManageServers: () -> Unit,
    onItemClick: (item: FindroidItem) -> Unit,
    onConnectClick: (() -> Unit)? = null,
    hasConnectDevices: Boolean = false,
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
        watchLater = remember(watchLater, personal.watchLater) {
            val ids = personal.watchLater.toSet()
            watchLater.filter { it.id in ids }
        },
        watchLaterError = watchLaterError,
        onSaveRows = personalViewModel::saveRows,
        onConnectClick = onConnectClick,
        hasConnectDevices = hasConnectDevices,
        onAction = remember(
            context,
            onItemClick,
            onLibraryClick,
            onSearchClick,
            onBrowseClick,
            onSettingsClick,
            onManageServers,
            viewModel,
        ) {
            { action: HomeAction ->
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
                is HomeAction.OnBrowseClick -> onBrowseClick()
                is HomeAction.OnSettingsClick -> onSettingsClick()
                is HomeAction.OnManageServers -> onManageServers()
                else -> Unit
            }
            viewModel.onAction(action)
        }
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
    onConnectClick: (() -> Unit)? = null,
    hasConnectDevices: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val safePadding = rememberSafePadding(handleStartInsets = false)

    val paddingStart = safePadding.start + 20.dp
    val paddingEnd = safePadding.end + 20.dp
    val paddingBottom = safePadding.bottom + MaterialTheme.spacings.default

    val itemsPadding = PaddingValues(start = paddingStart, end = paddingEnd)

    var editHome by rememberSaveable(personal.profile) { mutableStateOf(false) }
    var showErrorDialog by rememberSaveable { mutableStateOf(false) }
    val showServerSelectionSheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    var showServerSelectionBottomSheet by remember { mutableStateOf(false) }

    val resumeItems = state.resumeSection?.homeSection?.items.orEmpty()
    val resumeIds = remember(resumeItems) { resumeItems.map { it.id }.toSet() }
    val suggestionsSection = state.suggestionsSection
    val suggestions = suggestionsSection?.items.orEmpty()
    val latestPool = remember(state.views) { state.views.flatMap { it.view.items } }
    val heroSlides =
        remember(suggestions, latestPool, resumeIds, resumeItems) {
            val picked = LinkedHashMap<java.util.UUID, FindroidItem>()
            val interleaved = buildList {
                val maxLen = maxOf(latestPool.size, suggestions.size)
                for (i in 0 until maxLen) {
                    latestPool.getOrNull(i)?.let(::add)
                    suggestions.getOrNull(i)?.let(::add)
                }
            }
            for (item in interleaved) {
                if (picked.size >= 6) break
                if (item.id !in resumeIds && item.images.backdrop != null) {
                    picked.putIfAbsent(item.id, item)
                }
            }
            if (picked.size < 6) {
                for (item in interleaved) {
                    if (picked.size >= 6) break
                    if (item.id !in resumeIds) picked.putIfAbsent(item.id, item)
                }
            }
            if (picked.isEmpty()) {
                for (item in resumeItems.take(6)) picked.putIfAbsent(item.id, item)
            }
            picked.values.toList()
        }
    val featured = heroSlides.firstOrNull()
    val heroIds = remember(heroSlides) { heroSlides.map { it.id }.toSet() }
    val discovery = remember(suggestions, heroIds) { suggestions.filterNot { it.id in heroIds } }
    val resumeSectionDropped =
        remember(state.resumeSection) {
            state.resumeSection?.homeSection?.let { section ->
                section.copy(items = section.items.drop(1))
            }
        }
    val offline = LocalOfflineMode.current

    Column(
        modifier =
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(top = safePadding.top)
                .semantics { isTraversalGroup = true },
    ) {
        HomeHeader(
            serverName = state.server?.name.orEmpty(),
            onServerClick = { showServerSelectionBottomSheet = true },
            onSearchClick = { onAction(HomeAction.OnSearchClick) },
            onUserClick = { onAction(HomeAction.OnSettingsClick) },
            onCustomize = if (personal.profile == null) null else ({ editHome = true }),
            modifier = Modifier.padding(itemsPadding),
            onConnectClick = onConnectClick,
            hasConnectDevices = hasConnectDevices,
        )

        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = { onAction(HomeAction.OnRetryClick) },
            modifier = Modifier.weight(1f),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().semantics { traversalIndex = 1f },
                contentPadding = PaddingValues(top = 12.dp, bottom = paddingBottom),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (state.error != null) {
                    item(key = "home_error", contentType = "error") {
                        ErrorCard(
                            onShowStacktrace = { showErrorDialog = true },
                            onRetryClick = { onAction(HomeAction.OnRetryClick) },
                            modifier = Modifier.fillMaxWidth().padding(itemsPadding),
                        )
                    }
                }
                if (heroSlides.isNotEmpty()) {
                    item(key = "featured", contentType = "featured") {
                        HomeFeatureCarousel(
                            items = heroSlides,
                            onDetails = { onAction(HomeAction.OnItemClick(it)) },
                            onPlay = { onAction(HomeAction.OnResumeClick(it)) },
                            modifier = Modifier.padding(itemsPadding),
                        )
                    }
                }
                if (
                    !offline &&
                        !state.isLoading &&
                        state.error == null &&
                        featured == null &&
                        state.nextUpSection == null &&
                        state.views.isEmpty() &&
                        watchLater.isEmpty()
                ) {
                    item(key = "empty_home", contentType = "empty") {
                        HomeEmpty(modifier = Modifier.padding(itemsPadding)) {
                            onAction(HomeAction.OnBrowseClick)
                        }
                    }
                }
                for (row in personal.rows) {
                    if (row == HomeRow.RECENTLY_ADDED) {
                        items(state.views, key = { it.id }, contentType = { "view" }) { view ->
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
                            HomeRow.CONTINUE_WATCHING ->
                                resumeSectionDropped?.takeIf { it.items.isNotEmpty() }
                            HomeRow.NEXT_UP -> state.nextUpSection?.homeSection
                            HomeRow.WATCH_LATER ->
                                watchLater.takeIf { it.isNotEmpty() }?.let(::watchLaterSection)
                            HomeRow.RECENTLY_ADDED -> null
                        }
                    if (section != null) {
                        item(key = section.id, contentType = "section") {
                            HomeSection(
                                section,
                                itemsPadding,
                                onAction,
                                modifier = Modifier.animateItem(),
                                direction =
                                    if (row == HomeRow.WATCH_LATER) Direction.VERTICAL
                                    else Direction.HORIZONTAL,
                            )
                        }
                    } else if (row == HomeRow.WATCH_LATER && watchLaterError) {
                        item(key = "watch_later_error", contentType = "error") {
                            Text(
                                stringResource(R.string.watch_later_load_error),
                                Modifier.padding(itemsPadding),
                            )
                        }
                    }
                }
                if (suggestionsSection != null && discovery.isNotEmpty()) {
                    item(key = "suggestions", contentType = "section") {
                        HomeSection(
                            HomeShelf(
                                suggestionsSection.id,
                                UiText.StringResource(R.string.studio_for_you),
                                discovery,
                            ),
                            itemsPadding,
                            onAction,
                            direction = Direction.VERTICAL,
                        )
                    }
                }
            }
        }

        state.error
            ?.takeIf { showErrorDialog }
            ?.let { error ->
                ErrorDialog(exception = error, onDismissRequest = { showErrorDialog = false })
            }
    }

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

@Composable
private fun HomeEmpty(modifier: Modifier = Modifier, onBrowse: () -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.studio_empty_home_title),
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            stringResource(R.string.studio_empty_home_detail),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.material3.Button(onClick = onBrowse, shape = MaterialTheme.shapes.medium) {
            Text(stringResource(R.string.studio_browse_library))
        }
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
