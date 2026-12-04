package dev.jdtech.jellyfin

import android.app.Activity
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.window.core.layout.WindowSizeClass
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.film.presentation.search.SearchAction
import dev.jdtech.jellyfin.film.presentation.search.SearchViewModel
import dev.jdtech.jellyfin.models.CollectionType
import dev.jdtech.jellyfin.models.FindroidBoxSet
import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidFolder
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.navigation.navigateOrReuse
import dev.jdtech.jellyfin.navigation.resumedAction
import dev.jdtech.jellyfin.presentation.components.StudioNavigation
import dev.jdtech.jellyfin.presentation.connect.ConnectMiniBar
import dev.jdtech.jellyfin.presentation.connect.ConnectViewModel
import dev.jdtech.jellyfin.presentation.connect.FindroidConnectSheet
import dev.jdtech.jellyfin.presentation.connect.IncomingConnectEvent
import dev.jdtech.jellyfin.presentation.film.CollectionScreen
import dev.jdtech.jellyfin.presentation.film.DownloadsScreen
import dev.jdtech.jellyfin.presentation.film.EpisodeScreen
import dev.jdtech.jellyfin.presentation.film.FavoritesScreen
import dev.jdtech.jellyfin.presentation.film.HomeScreen
import dev.jdtech.jellyfin.presentation.film.LibraryScreen
import dev.jdtech.jellyfin.presentation.film.MediaScreen
import dev.jdtech.jellyfin.presentation.film.MovieScreen
import dev.jdtech.jellyfin.presentation.film.PersonScreen
import dev.jdtech.jellyfin.presentation.film.SeasonScreen
import dev.jdtech.jellyfin.presentation.film.ShowScreen
import dev.jdtech.jellyfin.presentation.film.components.FilmSearchBar
import dev.jdtech.jellyfin.presentation.seerr.SeerrScreen
import dev.jdtech.jellyfin.presentation.settings.AboutScreen
import dev.jdtech.jellyfin.presentation.settings.SettingsFileEditScreen
import dev.jdtech.jellyfin.presentation.settings.SettingsScreen
import dev.jdtech.jellyfin.presentation.settings.SubtitleStyleScreen
import dev.jdtech.jellyfin.presentation.setup.addresses.ServerAddressesScreen
import dev.jdtech.jellyfin.presentation.setup.addserver.AddServerScreen
import dev.jdtech.jellyfin.presentation.setup.login.LoginScreen
import dev.jdtech.jellyfin.presentation.setup.permission.PermissionScreen
import dev.jdtech.jellyfin.presentation.setup.servers.ServersScreen
import dev.jdtech.jellyfin.presentation.setup.users.UsersScreen
import dev.jdtech.jellyfin.presentation.setup.welcome.WelcomeScreen
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionAction
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionViewModel
import java.util.UUID
import kotlinx.coroutines.launch

private val TOP_LEVEL_ROUTES = setOf(HomeRoute, MediaRoute, DiscoverRoute, DownloadsRoute)
private val GLOBAL_TRANSITION_SPEC = fadeIn(tween(300)) togetherWith fadeOut(tween(300))

data class TabBarItem(
    @param:StringRes val title: Int,
    @param:DrawableRes val icon: Int,
    val route: NavKey,
    val enabled: Boolean = true,
)

val homeTab =
    TabBarItem(title = CoreR.string.title_home, icon = CoreR.drawable.ic_home, route = HomeRoute)

val mediaTab =
    TabBarItem(
        title = R.string.studio_library,
        icon = CoreR.drawable.ic_library,
        route = MediaRoute,
    )

private val discoverTab =
    TabBarItem(
        title = R.string.seerr_discover,
        icon = R.drawable.ic_studio_compass,
        route = DiscoverRoute,
    )

val downloadsTab =
    TabBarItem(
        title = CoreR.string.title_download,
        icon = CoreR.drawable.ic_download,
        route = DownloadsRoute,
    )

@Composable
fun NavigationRoot(
    hasServers: Boolean,
    hasCurrentServer: Boolean,
    hasCurrentUser: Boolean,
) {
    val setupComplete = hasServers && hasCurrentServer && hasCurrentUser

    val setupStartRoute: NavKey =
        when {
            hasServers && hasCurrentServer -> UsersRoute
            hasServers -> ServersRoute
            else -> WelcomeRoute
        }

    // Navigation state for both modes is hoisted so that it survives switching between them.
    val setupBackStack = rememberNavBackStack(setupStartRoute)
    val navigationState =
        rememberNavigationState(
            startRoute = HomeRoute,
            topLevelRoutes = TOP_LEVEL_ROUTES,
        )
    val navigator = remember(navigationState) { Navigator(navigationState) }

    // The entry decorators hold the per-entry SavedState and ViewModel stores. They must be
    // hoisted as well, otherwise the retained state would be discarded when switching modes.
    val saveableStateHolderDecorator = rememberSaveableStateHolderNavEntryDecorator<NavKey>()
    val viewModelStoreDecorator = rememberViewModelStoreNavEntryDecorator<NavKey>()
    val entryDecorators =
        remember(saveableStateHolderDecorator, viewModelStoreDecorator) {
            listOf(saveableStateHolderDecorator, viewModelStoreDecorator)
        }

    val searchBarState = rememberSearchBarState()

    // Live setup condition: keep the back stacks in a consistent state across mode switches. The
    // stacks are reconciled during composition (rather than in a LaunchedEffect, which only runs
    // after the first frame has been composed) so the first frame of the new mode already shows
    // the right screen.
    val appliedSetupMode = remember { AppliedSetupMode(setupComplete) }
    if (appliedSetupMode.setupComplete != setupComplete) {
        if (setupComplete) {
            // Setup completed: discard the setup flow and land on Home.
            navigator.navigateHome()
        } else {
            // Setup became incomplete: restart the setup flow at the appropriate screen.
            setupBackStack.clear()
            setupBackStack.add(setupStartRoute)
        }
        appliedSetupMode.setupComplete = setupComplete
    }

    // The activity-scoped permission ViewModel is shared by the interstitial and the setup screen.
    val permissionViewModel: PermissionViewModel = hiltViewModel()
    val permissionState by permissionViewModel.state.collectAsStateWithLifecycle()

    if (setupComplete) {
        // Upgrader interstitial: shown before the home screen until the user decides or
        // dismisses it for this session.
        if (permissionState.showInterstitial) {
            PermissionScreen(
                viewModel = permissionViewModel,
                onDecided = {},
                onBackPressed = { permissionViewModel.onAction(PermissionAction.OnDismiss) },
            )
        } else {
            MainNavigation(
                navigationState = navigationState,
                navigator = navigator,
                entryDecorators = entryDecorators,
                isOfflineMode = LocalOfflineMode.current,
                searchBarState = searchBarState,
                permissionViewModel = permissionViewModel,
                permissionApplicable = permissionState.currentRequest != null,
            )
        }
    } else {
        SetupNavigation(
            backStack = setupBackStack,
            entryDecorators = entryDecorators,
            permissionViewModel = permissionViewModel,
            permissionApplicable = permissionState.currentRequest != null,
        )
    }
}

/**
 * Remembers the setup mode that the back stacks were last reconciled for. Deliberately not
 * observable state: it is written during composition, which must not schedule recompositions.
 */
private class AppliedSetupMode(var setupComplete: Boolean)

@Composable
private fun MainNavigation(
    navigationState: NavigationState,
    navigator: Navigator,
    entryDecorators: List<NavEntryDecorator<NavKey>>,
    isOfflineMode: Boolean,
    searchBarState: SearchBarState,
    permissionViewModel: PermissionViewModel,
    permissionApplicable: Boolean,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val connectViewModel: ConnectViewModel = hiltViewModel()
    val connectSessions by connectViewModel.sessions.collectAsStateWithLifecycle()
    val connectRefreshing by connectViewModel.isRefreshing.collectAsStateWithLifecycle()
    var showConnectSheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(isOfflineMode) {
        connectViewModel.setMonitoring(!isOfflineMode)
    }

    LaunchedEffect(connectViewModel, context) {
        connectViewModel.incoming.collect { event ->
            when (event) {
                is IncomingConnectEvent.PlayItem -> {
                    context.startActivity(
                        Intent(context, PlayerActivity::class.java).apply {
                            putExtra("itemId", event.itemId.toString())
                            putExtra("itemKind", event.itemKind)
                            putExtra("startFromBeginning", false)
                            event.startPositionMs?.let { putExtra("startPositionMs", it) }
                        },
                    )
                }
                is IncomingConnectEvent.GeneralCommand -> {
                    if (event.name.equals("GoHome", ignoreCase = true)) {
                        navigator.navigateHome()
                    } else if (event.name.equals("SendString", ignoreCase = true)) {
                        scope.launch { searchBarState.animateToExpanded() }
                        navigator.navigate(MediaRoute)
                    }
                }
                is IncomingConnectEvent.Playstate -> Unit
            }
        }
    }

    val navigationItems =
        when (isOfflineMode) {
            false -> listOf(homeTab, mediaTab, discoverTab, downloadsTab)
            true -> listOf(homeTab, downloadsTab)
        }
    val tabRoutes = navigationItems.map { it.route }

    val topLevelRoute = navigationState.topLevelRoute
    val atTabRoot = navigationState.currentBackStack().last() == topLevelRoute
    val showBottomBar =
        atTabRoot &&
            topLevelRoute in tabRoutes &&
            searchBarState.targetValue != SearchBarValue.Expanded

    // The search bar belongs to the Media tab: collapse it when the active top level route
    // changes away from Media (e.g. via the home button on a detail screen) so that the bottom
    // bar is shown again.
    LaunchedEffect(topLevelRoute) {
        if (topLevelRoute != MediaRoute && searchBarState.targetValue == SearchBarValue.Expanded) {
            scope.launch { searchBarState.animateToCollapsed() }
        }
    }

    val rail =
        currentWindowAdaptiveInfo()
            .windowSizeClass
            .isWidthAtLeastBreakpoint(
                WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND,
            )

    val view = LocalView.current
    DisposableEffect(view, showBottomBar, rail) {
        val activity = view.context as? Activity
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, view) }
        val wasLight = controller?.isAppearanceLightNavigationBars
        if (showBottomBar && !rail) controller?.isAppearanceLightNavigationBars = false
        onDispose { if (wasLight != null) controller.isAppearanceLightNavigationBars = wasLight }
    }

    val entryProvider = entryProvider {
        mainEntries(
            navigator = navigator,
            onConnectClick = {
                connectViewModel.refresh()
                showConnectSheet = true
            },
            hasConnectDevices = connectSessions.isNotEmpty(),
            searchBarState = searchBarState,
            permissionViewModel = permissionViewModel,
            permissionApplicable = permissionApplicable,
        )
    }

    val activeRemoteSession =
        if (!isOfflineMode) connectSessions.firstOrNull { it.nowPlaying != null } else null

    val miniBar: @Composable () -> Unit = {
        activeRemoteSession?.let { session ->
            ConnectMiniBar(
                session = session,
                onOpen = {
                    connectViewModel.refresh()
                    showConnectSheet = true
                },
                onTogglePlayPause = { connectViewModel.playstate(session.id, "PlayPause") },
            )
        }
    }

    val display: @Composable () -> Unit = {
        NavDisplay(
            entries = navigationState.toDecoratedEntries(entryDecorators, entryProvider),
            onBack = { navigator.goBack() },
            transitionSpec = { GLOBAL_TRANSITION_SPEC },
            popTransitionSpec = { GLOBAL_TRANSITION_SPEC },
            predictivePopTransitionSpec = { _ -> GLOBAL_TRANSITION_SPEC },
        )
    }
    val navigation: @Composable () -> Unit = {
        if (showBottomBar) {
            StudioNavigation(navigationItems, topLevelRoute, rail) { item ->
                if (item.route == MediaRoute && topLevelRoute == MediaRoute) {
                    scope.launch { searchBarState.animateToExpanded() }
                }
                navigator.navigate(item.route)
            }
        }
    }
    if (rail) {
        Row(Modifier.fillMaxSize()) {
            navigation()
            Column(Modifier.weight(1f)) {
                Box(Modifier.weight(1f)) { display() }
                miniBar()
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { display() }
            miniBar()
            navigation()
        }
    }

    if (showConnectSheet) {
        FindroidConnectSheet(
            sessions = connectSessions,
            isRefreshing = connectRefreshing,
            onDismiss = { showConnectSheet = false },
            onRefresh = { connectViewModel.refresh() },
            onPlaystate = { id, cmd, seekMs -> connectViewModel.playstate(id, cmd, seekMs) },
            onCommand = { id, name, args -> connectViewModel.command(id, name, args) },
            onInstantCommand = { id, name, args -> connectViewModel.instantCommand(id, name, args) },
            onPullHere = { session ->
                val item = session.nowPlaying ?: return@FindroidConnectSheet
                if (session.supportsRemote) {
                    connectViewModel.playstate(session.id, "Stop")
                }
                showConnectSheet = false
                context.startActivity(
                    Intent(context, PlayerActivity::class.java).apply {
                        putExtra("itemId", item.id.toString())
                        putExtra("itemKind", item.type)
                        putExtra("startFromBeginning", false)
                        putExtra("startPositionMs", session.positionMs)
                    },
                )
            },
        )
    }
}

@Composable
private fun SetupNavigation(
    backStack: NavBackStack<NavKey>,
    entryDecorators: List<NavEntryDecorator<NavKey>>,
    permissionViewModel: PermissionViewModel,
    permissionApplicable: Boolean,
) {
    val navigate: (NavKey) -> Unit = backStack::add
    val goBack: () -> Unit = { backStack.removeLastOrNull() }
    val navigateOrReuse: (NavKey) -> Unit = backStack::navigateOrReuse

    val entryProvider = entryProvider {
        setupEntries(
            navigate = navigate,
            goBack = goBack,
            navigateOrReuse = navigateOrReuse,
            showBack = backStack.size > 1,
            onSetupComplete = {},
            permissionViewModel = permissionViewModel,
            permissionApplicable = permissionApplicable,
        )
    }

    NavDisplay(
        backStack = backStack,
        onBack = goBack,
        entryDecorators = entryDecorators,
        entryProvider = entryProvider,
        transitionSpec = { GLOBAL_TRANSITION_SPEC },
        popTransitionSpec = { GLOBAL_TRANSITION_SPEC },
        predictivePopTransitionSpec = { _ -> GLOBAL_TRANSITION_SPEC },
    )
}

/**
 * Registers the setup flow entries.
 *
 * The same entries serve both the dedicated setup mode and the setup flow reached from the main UI
 * (e.g. via "manage servers" in Settings). [onSetupComplete] captures the difference: in setup mode
 * completing the flow flips the live condition to the main UI (a no-op), while in the main UI it
 * navigates home. It is invoked through the nearest entry's RESUMED guard.
 */
private fun EntryProviderScope<NavKey>.setupEntries(
    navigate: (NavKey) -> Unit,
    goBack: () -> Unit,
    navigateOrReuse: (NavKey) -> Unit,
    showBack: Boolean,
    onSetupComplete: () -> Unit,
    permissionViewModel: PermissionViewModel,
    permissionApplicable: Boolean,
) {
    entry<WelcomeRoute> {
        WelcomeScreen(
            onContinueClick =
                dropUnlessResumed {
                    navigate(if (permissionApplicable) PermissionRoute else ServersRoute)
                },
        )
    }
    entry<PermissionRoute> {
        PermissionScreen(
            viewModel = permissionViewModel,
            onDecided =
                dropUnlessResumed {
                    // Pop the permission entry so back from Servers returns to Welcome.
                    goBack()
                    navigate(ServersRoute)
                },
        )
    }
    entry<ServersRoute> {
        ServersScreen(
            navigateToUsers = dropUnlessResumed { navigateOrReuse(UsersRoute) },
            navigateToAddresses =
                resumedAction { serverId -> navigate(ServerAddressesRoute(serverId)) },
            onAddClick = dropUnlessResumed { navigate(AddServerRoute) },
            onBackClick = dropUnlessResumed { goBack() },
            showBack = showBack,
        )
    }
    entry<AddServerRoute> {
        AddServerScreen(
            onSuccess = dropUnlessResumed { navigateOrReuse(UsersRoute) },
            onBackClick = dropUnlessResumed { goBack() },
        )
    }
    entry<ServerAddressesRoute> { key ->
        ServerAddressesScreen(
            serverId = key.serverId,
            navigateBack = dropUnlessResumed { goBack() },
        )
    }
    entry<UsersRoute> {
        UsersScreen(
            navigateToHome = dropUnlessResumed { onSetupComplete() },
            onChangeServerClick = dropUnlessResumed { navigateOrReuse(ServersRoute) },
            onAddClick = dropUnlessResumed { navigate(LoginRoute()) },
            onBackClick = dropUnlessResumed { goBack() },
            onPublicUserClick =
                resumedAction { username -> navigate(LoginRoute(username = username)) },
            showBack = showBack,
        )
    }
    entry<LoginRoute> { key ->
        LoginScreen(
            onSuccess = dropUnlessResumed { onSetupComplete() },
            onChangeServerClick = dropUnlessResumed { navigateOrReuse(ServersRoute) },
            onBackClick = dropUnlessResumed { goBack() },
            prefilledUsername = key.username,
        )
    }
}

private fun EntryProviderScope<NavKey>.mainEntries(
    navigator: Navigator,
    onConnectClick: () -> Unit,
    hasConnectDevices: Boolean,
    searchBarState: SearchBarState,
    permissionViewModel: PermissionViewModel,
    permissionApplicable: Boolean,
) {
    setupEntries(
        navigate = navigator::navigate,
        goBack = navigator::goBack,
        navigateOrReuse = navigator::navigateOrReuse,
        showBack = true,
        onSetupComplete = { navigator.navigateHome() },
        permissionViewModel = permissionViewModel,
        permissionApplicable = permissionApplicable,
    )
    entry<HomeRoute> {
        HomeScreen(
            onLibraryClick =
                resumedAction { library ->
                    navigator.navigate(
                        LibraryRoute(
                            libraryId = library.id.toString(),
                            libraryName = library.name,
                            libraryType = library.type,
                        ),
                    )
                },
            onSearchClick = dropUnlessResumed { navigator.navigate(SearchRoute) },
            onBrowseClick = dropUnlessResumed { navigator.navigate(MediaRoute) },
            onSettingsClick =
                dropUnlessResumed {
                    navigator.navigate(SettingsRoute(indexes = listOf(CoreR.string.title_settings)))
                },
            onManageServers = dropUnlessResumed { navigator.navigate(ServersRoute) },
            onItemClick = resumedAction { item -> navigateToItem(navigator, item) },
            onConnectClick = dropUnlessResumed { onConnectClick() },
            hasConnectDevices = hasConnectDevices,
        )
    }
    entry<MediaRoute> {
        MediaScreen(
            onItemClick = resumedAction { item -> navigateToItem(navigator, item) },
            onFavoritesClick = dropUnlessResumed { navigator.navigate(FavoritesRoute) },
            searchBarState = searchBarState,
            onViewRequests = dropUnlessResumed { navigator.navigate(SeerrRequestsRoute) },
        )
    }
    entry<DiscoverRoute> {
        SeerrScreen(onSearchClick = dropUnlessResumed { navigator.navigate(SearchRoute) })
    }
    entry<SeerrRequestsRoute> {
        SeerrScreen(
            onSearchClick = dropUnlessResumed { navigator.navigateOrReuse(SearchRoute) },
            startOnRequests = true,
        )
    }
    entry<SearchRoute> {
        val viewModel: SearchViewModel = hiltViewModel()
        val state by viewModel.state.collectAsStateWithLifecycle()
        val expandedSearch = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
        val openItem = resumedAction<FindroidItem> { item -> navigateToItem(navigator, item) }
        FilmSearchBar(
            state = state,
            searchBarState = expandedSearch,
            onAction = { action ->
                when (action) {
                    is SearchAction.OnItemClick -> openItem(action.item)
                    else -> viewModel.onAction(action)
                }
            },
            onClose = dropUnlessResumed { navigator.goBack() },
            onViewRequests = dropUnlessResumed { navigator.navigate(SeerrRequestsRoute) },
        )
    }
    entry<DownloadsRoute> {
        DownloadsScreen(
            onItemClick =
                resumedAction { item ->
                    navigateToItem(
                        navigator,
                        item,
                    )
                },
        )
    }
    entry<LibraryRoute> { key ->
        LibraryScreen(
            libraryId = UUID.fromString(key.libraryId),
            libraryName = key.libraryName,
            libraryType = key.libraryType,
            onItemClick = resumedAction { item -> navigateToItem(navigator, item) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<CollectionRoute> { key ->
        CollectionScreen(
            collectionId = UUID.fromString(key.collectionId),
            collectionName = key.collectionName,
            onItemClick = resumedAction { item -> navigateToItem(navigator, item) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<FavoritesRoute> {
        FavoritesScreen(
            onItemClick = resumedAction { item -> navigateToItem(navigator, item) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<MovieRoute> { key ->
        MovieScreen(
            movieId = UUID.fromString(key.movieId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToPerson =
                resumedAction { personId ->
                    navigator.navigate(PersonRoute(personId = personId.toString()))
                },
        )
    }
    entry<ShowRoute> { key ->
        ShowScreen(
            showId = UUID.fromString(key.showId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToItem =
                resumedAction { item ->
                    navigateToItem(
                        navigator,
                        item,
                    )
                },
            navigateToPerson =
                resumedAction { personId ->
                    navigator.navigate(PersonRoute(personId = personId.toString()))
                },
        )
    }
    entry<SeasonRoute> { key ->
        SeasonScreen(
            seasonId = UUID.fromString(key.seasonId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToItem =
                resumedAction { item ->
                    navigateToItem(
                        navigator,
                        item,
                    )
                },
            navigateToSeries =
                resumedAction { seriesId ->
                    navigator.navigateOrReuse(ShowRoute(showId = seriesId.toString()))
                },
        )
    }
    entry<EpisodeRoute> { key ->
        EpisodeScreen(
            episodeId = UUID.fromString(key.episodeId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToPerson =
                resumedAction { personId ->
                    navigator.navigate(PersonRoute(personId = personId.toString()))
                },
            navigateToSeason =
                resumedAction { seasonId ->
                    navigator.navigateOrReuse(SeasonRoute(seasonId = seasonId.toString()))
                },
        )
    }
    entry<PersonRoute> { key ->
        PersonScreen(
            personId = UUID.fromString(key.personId),
            navigateBack = dropUnlessResumed { navigator.goBack() },
            navigateHome = dropUnlessResumed { navigator.navigateHome() },
            navigateToItem =
                resumedAction { item ->
                    navigateToItem(
                        navigator,
                        item,
                    )
                },
        )
    }
    entry<SettingsRoute> { key ->
        SettingsScreen(
            indexes = key.indexes,
            navigateToSettings =
                resumedAction { indexes -> navigator.navigate(SettingsRoute(indexes = indexes)) },
            navigateToSettingsFileEdit =
                resumedAction { filePath ->
                    navigator.navigate(SettingsFileEditRoute(filePath = filePath))
                },
            navigateToServers = dropUnlessResumed { navigator.navigate(ServersRoute) },
            navigateToUsers = dropUnlessResumed { navigator.navigate(UsersRoute) },
            navigateToAbout = dropUnlessResumed { navigator.navigate(AboutRoute) },
            navigateToSubtitleStyle = dropUnlessResumed { navigator.navigate(SubtitleStyleRoute) },
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<SubtitleStyleRoute> {
        SubtitleStyleScreen(navigateBack = dropUnlessResumed { navigator.goBack() })
    }
    entry<SettingsFileEditRoute> { key ->
        SettingsFileEditScreen(
            filePath = key.filePath,
            navigateBack = dropUnlessResumed { navigator.goBack() },
        )
    }
    entry<AboutRoute> { AboutScreen(navigateBack = dropUnlessResumed { navigator.goBack() }) }
}

private fun navigateToItem(navigator: Navigator, item: FindroidItem) {
    when (item) {
        is FindroidBoxSet ->
            navigator.navigate(
                CollectionRoute(collectionId = item.id.toString(), collectionName = item.name),
            )
        is FindroidMovie -> navigator.navigate(MovieRoute(movieId = item.id.toString()))
        is FindroidShow -> navigator.navigate(ShowRoute(showId = item.id.toString()))
        is FindroidSeason -> navigator.navigate(SeasonRoute(seasonId = item.id.toString()))
        is FindroidEpisode -> navigator.navigate(EpisodeRoute(episodeId = item.id.toString()))
        is FindroidCollection ->
            navigator.navigate(
                LibraryRoute(
                    libraryId = item.id.toString(),
                    libraryName = item.name,
                    libraryType = item.type,
                ),
            )
        is FindroidFolder ->
            navigator.navigate(
                LibraryRoute(
                    libraryId = item.id.toString(),
                    libraryName = item.name,
                    libraryType = CollectionType.Folders,
                ),
            )
        else -> Unit
    }
}
