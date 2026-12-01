package dev.jdtech.jellyfin.presentation.seerr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.allowHardware
import coil3.request.crossfade
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.ProjectorCoral
import dev.jdtech.jellyfin.presentation.theme.ProjectorInk
import dev.jdtech.jellyfin.presentation.theme.ProjectorIvory
import dev.jdtech.jellyfin.presentation.theme.ProjectorLime
import dev.jdtech.jellyfin.presentation.theme.synopsisTextStyle
import java.io.IOException
import kotlinx.coroutines.flow.first

@Composable
internal fun SeerrScreen(viewModel: SeerrViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val connection = state.connection
    val grid = rememberLazyGridState()
    var filtersOpen by remember { mutableStateOf(false) }
    var search by rememberSaveable(state.query) { mutableStateOf(state.query) }
    var reconnect by remember(connection, state.configuring) { mutableStateOf(false) }
    BackHandler(state.selected != null || state.configuring) {
        if (state.selected != null) viewModel.closeTitle() else viewModel.configure(false)
    }

    if (
        filtersOpen && connection != null && state.feed in listOf(SeerrFeed.Movies, SeerrFeed.Shows)
    ) {
        SeerrFilters(
            state.feed.kind!!,
            state.filters[state.feed].orEmpty(),
            connection,
            viewModel,
            close = { filtersOpen = false },
            apply = {
                filtersOpen = false
                search = ""
                viewModel.applyFilters(it)
                grid.requestScrollToItem(0)
            },
        )
    }

    Box(
        Modifier.fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            ),
    ) {
        when {
            !state.ready -> LinearProgressIndicator(Modifier.fillMaxWidth())
            connection == null || state.configuring -> {
                SeerrSetup(
                    connection = connection,
                    reconnect = reconnect,
                    onReconnect = { reconnect = true },
                    onBack = if (connection != null) ({ viewModel.configure(false) }) else null,
                    busy = state.busy,
                    error = state.error,
                    connect = viewModel::connect,
                    saveAddress = viewModel::configureAddress,
                    disconnect = viewModel::disconnect,
                )
            }
            state.selected != null ->
                SeerrDetails(
                    title = checkNotNull(state.selected),
                    state = state,
                    connection = connection,
                    viewModel = viewModel,
                )
            else -> {
                if (state.more && !state.busy && state.error.isEmpty()) {
                    LaunchedEffect(grid, state.feed, state.query, state.titles, state.requests) {
                        snapshotFlow {
                            val layout = grid.layoutInfo
                            val lastVisible =
                                layout.visibleItemsInfo.lastOrNull()?.index
                                    ?: return@snapshotFlow false
                            lastVisible >= layout.totalItemsCount - 4
                        }
                            .first { it }
                        viewModel.load(append = true)
                    }
                }
                val focus = LocalFocusManager.current
                val submit = {
                    focus.clearFocus()
                    viewModel.search(search)
                    grid.requestScrollToItem(0)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(139.dp),
                    modifier = Modifier.fillMaxSize(),
                    state = grid,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.seerr_discover),
                                    style = MaterialTheme.typography.headlineLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { viewModel.configure(true) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        painterResource(CoreR.drawable.ic_settings),
                                        stringResource(R.string.seerr_connection),
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = search,
                                onValueChange = { search = it },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text(stringResource(R.string.seerr_search)) },
                                leadingIcon = {
                                    IconButton(onClick = submit, enabled = search.isNotBlank()) {
                                        Icon(
                                            painterResource(CoreR.drawable.ic_search),
                                            stringResource(R.string.seerr_search),
                                        )
                                    }
                                },
                                trailingIcon =
                                    if (search.isNotEmpty())
                                        ({
                                            IconButton(
                                                onClick = {
                                                    search = ""
                                                    viewModel.search("")
                                                    grid.requestScrollToItem(0)
                                                },
                                            ) {
                                                Icon(
                                                    painterResource(CoreR.drawable.ic_x),
                                                    stringResource(R.string.seerr_clear),
                                                )
                                            }
                                        })
                                    else null,
                                shape = RoundedCornerShape(16.dp),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submit() }),
                            )
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SeerrFeed.entries.forEach { feed ->
                                    FilterChip(
                                        selected = state.feed == feed && state.query.isBlank(),
                                        onClick = {
                                            search = ""
                                            viewModel.selectFeed(feed)
                                            grid.requestScrollToItem(0)
                                        },
                                        label = { Text(stringResource(feed.label())) },
                                    )
                                }
                                if (
                                    state.query.isBlank() &&
                                        state.feed in listOf(SeerrFeed.Movies, SeerrFeed.Shows)
                                ) {
                                    val activeCount =
                                        filterCount(state.filters[state.feed].orEmpty())
                                    FilterChip(
                                        selected = activeCount > 0,
                                        onClick = { filtersOpen = true },
                                        label = {
                                            Text(
                                                if (activeCount > 0)
                                                    stringResource(
                                                        R.string.seerr_filters_active,
                                                        activeCount,
                                                    )
                                                else stringResource(R.string.seerr_filters),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (state.feed == SeerrFeed.Requests) {
                        items(
                            state.requests,
                            key = { it.id },
                            span = { GridItemSpan(maxLineSpan) },
                        ) { request ->
                            val approved = request.status in listOf(2, 5)
                            Surface(
                                onClick = { viewModel.open(request.title) },
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SeerrArt(
                                        request.title.poster,
                                        Modifier.size(56.dp, 82.dp).clip(RoundedCornerShape(10.dp)),
                                    )
                                    Column(
                                        Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            request.title.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (request.seasons.isNotEmpty()) {
                                            Text(
                                                request.seasons
                                                    .map { seasonName(it) }
                                                    .joinToString(", "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color =
                                                if (approved) Color(0xFF232D19)
                                                else Color(0xFF22172F),
                                        ) {
                                            Text(
                                                stringResource(request.status.requestLabel()),
                                                color =
                                                    if (approved) ProjectorLime
                                                    else Color(0xFFF3DBFF),
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier =
                                                    Modifier.padding(
                                                        horizontal = 8.dp,
                                                        vertical = 3.dp,
                                                    ),
                                            )
                                        }
                                    }
                                    Icon(
                                        painterResource(CoreR.drawable.ic_arrow_right),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else {
                        items(state.titles, key = SeerrTitle::key) { title ->
                            Column(
                                modifier =
                                    Modifier.clip(RoundedCornerShape(14.dp)).clickable(
                                        role = Role.Button,
                                    ) {
                                        viewModel.open(title)
                                    },
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                SeerrArt(
                                    title.poster,
                                    Modifier.fillMaxWidth()
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(14.dp)),
                                ) {
                                    title.status.mediaLabel()?.let { label ->
                                        val isGood = title.status == 5
                                        val isBlocked = title.status == 6
                                        Surface(
                                            Modifier.align(Alignment.BottomStart).padding(8.dp),
                                            shape = RoundedCornerShape(8.dp),
                                            color =
                                                when {
                                                    isGood -> Color(0xFF232D19)
                                                    isBlocked -> Color(0xFF3A1E24)
                                                    else -> Color(0xFF22172F)
                                                },
                                            border =
                                                BorderStroke(
                                                    1.dp,
                                                    when {
                                                        isGood -> ProjectorLime.copy(alpha = 0.45f)
                                                        isBlocked -> ProjectorCoral.copy(alpha = 0.45f)
                                                        else -> Color(0x55D8B9FF)
                                                    },
                                                ),
                                        ) {
                                            Text(
                                                stringResource(label),
                                                color =
                                                    when {
                                                        isGood -> ProjectorLime
                                                        isBlocked -> ProjectorCoral
                                                        else -> Color(0xFFF3DBFF)
                                                    },
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier =
                                                    Modifier.padding(
                                                        horizontal = 8.dp,
                                                        vertical = 4.dp,
                                                    ),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    title.name,
                                    style = MaterialTheme.typography.titleMedium,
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
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        when {
                            state.busy -> SeerrProgress()
                            state.error.isNotEmpty() ->
                                SeerrError(state.error) { viewModel.load(append = state.more) }
                            !state.more && state.titles.isEmpty() && state.requests.isEmpty() -> {
                                val requests = state.feed == SeerrFeed.Requests
                                Column(
                                    Modifier.padding(vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        stringResource(
                                            if (requests) R.string.seerr_no_requests
                                            else R.string.seerr_no_results,
                                        ),
                                        style = MaterialTheme.typography.titleLarge,
                                    )
                                    if (state.query.isNotBlank())
                                        TextButton(onClick = { viewModel.search(state.query) }) {
                                            Text(stringResource(R.string.seerr_search_again))
                                        }
                                    if (requests)
                                        Text(
                                            stringResource(R.string.seerr_no_requests_hint),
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
private fun SeerrSetup(
    connection: SeerrConnection?,
    reconnect: Boolean,
    onReconnect: () -> Unit,
    onBack: (() -> Unit)?,
    busy: Boolean,
    error: String,
    connect: (String, String, String, Boolean, Boolean, Int) -> Unit,
    saveAddress: (Boolean, Int, String) -> Unit,
    disconnect: () -> Unit,
) {
    var address by
        rememberSaveable(connection?.address) { mutableStateOf(connection?.address.orEmpty()) }
    var follow by
        rememberSaveable(connection) { mutableStateOf(connection?.followJellyfin ?: false) }
    var port by
        rememberSaveable(connection) { mutableStateOf((connection?.port ?: 5055).toString()) }
    val validPort = port.toIntOrNull()?.takeIf { it in 1..65535 }
    var account by rememberSaveable { mutableStateOf("") }
    val password = remember { TextFieldState() }
    var local by rememberSaveable { mutableStateOf(false) }
    val fields = connection == null || reconnect
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null)
            TextButton(enabled = !busy, onClick = onBack) {
                Text(stringResource(R.string.seerr_back))
            }
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Icon(
                    painterResource(R.drawable.ic_studio_compass),
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    stringResource(
                        if (fields) R.string.seerr_connect else R.string.seerr_connection,
                    ),
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    if (fields) stringResource(R.string.seerr_intro)
                    else checkNotNull(connection).name,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!fields) Text(connection.address, style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.seerr_follow_jellyfin),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.seerr_follow_help),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = follow, onCheckedChange = { follow = it }, enabled = !busy)
        }
        if (follow) {
            OutlinedTextField(
                port,
                { port = it },
                Modifier.fillMaxWidth(),
                enabled = !busy,
                label = { Text(stringResource(R.string.seerr_port)) },
                singleLine = true,
                isError = validPort == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        } else {
            OutlinedTextField(
                address,
                { address = it },
                Modifier.fillMaxWidth(),
                enabled = !busy,
                label = { Text(stringResource(R.string.seerr_address)) },
                placeholder = { Text("http://192.168.1.10:5055") },
                supportingText = { Text(stringResource(R.string.seerr_address_help)) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
        }
        if (fields) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    !local,
                    {
                        local = false
                        account = ""
                    },
                    enabled = !busy,
                    label = { Text(stringResource(R.string.seerr_jellyfin_account)) },
                )
                FilterChip(
                    local,
                    {
                        local = true
                        account = ""
                    },
                    enabled = !busy,
                    label = { Text(stringResource(R.string.seerr_local_account)) },
                )
            }
            OutlinedTextField(
                account,
                { account = it },
                Modifier.fillMaxWidth(),
                enabled = !busy,
                label = {
                    Text(
                        stringResource(
                            if (local) R.string.seerr_email else R.string.seerr_username,
                        ),
                    )
                },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = if (local) KeyboardType.Email else KeyboardType.Text,
                        imeAction = ImeAction.Next,
                    ),
            )
            OutlinedSecureTextField(
                state = password,
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                label = { Text(stringResource(R.string.seerr_password)) },
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
            )
            Button(
                onClick = {
                    connect(
                        address,
                        account,
                        password.text.toString(),
                        local,
                        follow,
                        validPort ?: 5055,
                    )
                    password.clearText()
                },
                enabled =
                    !busy &&
                        (if (follow) validPort != null else address.isNotBlank()) &&
                        account.isNotBlank() &&
                        (password.text.isNotEmpty() || !local),
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            ) {
                Text(
                    stringResource(if (busy) R.string.seerr_connecting else R.string.seerr_sign_in),
                )
            }
        } else {
            Button(
                onClick = { saveAddress(follow, validPort ?: 5055, address) },
                enabled = !busy && (!follow || validPort != null),
            ) {
                Text(stringResource(R.string.seerr_save_connection))
            }
            Button(onClick = onReconnect, enabled = !busy) {
                Text(stringResource(R.string.seerr_reconnect))
            }
            TextButton(onClick = disconnect, enabled = !busy) {
                Text(stringResource(R.string.seerr_disconnect))
            }
        }
        if (error.isNotEmpty()) SeerrError(error)
    }
}

@Composable
private fun SeerrDetails(
    title: SeerrTitle,
    state: SeerrState,
    connection: SeerrConnection,
    viewModel: SeerrViewModel,
) {
    var confirm by remember(title.key) { mutableStateOf(false) }
    val eligible = title.canRequest()
    val selectSeasons = title.kind == "tv" && connection.partial && title.seasons.isNotEmpty()
    val count = state.selectedSeasons.size
    val selectedNames =
        title.seasons.filter { it.number in state.selectedSeasons }.map { seasonName(it.number) }
    val surface = MaterialTheme.colorScheme.surface
    val detailScroll = remember(title.key) { androidx.compose.foundation.ScrollState(0) }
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
                                ProjectorInk.copy(alpha = 0.25f),
                                Color.Transparent,
                                surface,
                            ),
                        ),
                    ),
            )
            Surface(
                onClick = viewModel::closeTitle,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp).heightIn(min = 48.dp),
                shape = RoundedCornerShape(24.dp),
                color = ProjectorInk.copy(alpha = 0.76f),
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
                        tint = ProjectorIvory,
                    )
                    Text(
                        stringResource(R.string.seerr_back),
                        color = ProjectorIvory,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        Column(
            Modifier.padding(horizontal = 22.dp).padding(bottom = 22.dp),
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
            if (!state.detailReady && state.busy) SeerrProgress()
            if (state.error.isNotEmpty())
                SeerrError(
                    state.error,
                    if (state.detailReady) null else ({ viewModel.open(title) }),
                )
            if (state.detailReady && selectSeasons) {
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
                                state.receipt == null &&
                                    !state.busy &&
                                    season.status !in 2..5 &&
                                    eligible
                            val checked = season.number in state.selectedSeasons
                            Row(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(checked, enabled = allowed, role = Role.Checkbox) {
                                        viewModel.toggleSeason(season.number)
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
            val receipt = state.receipt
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
                        TextButton(onClick = viewModel::viewRequests) {
                            Text(stringResource(R.string.seerr_requests))
                        }
                    }
                }
            } else if (state.detailReady && eligible) {
                val label =
                    when {
                        state.busy -> stringResource(R.string.seerr_sending)
                        title.kind == "movie" -> stringResource(R.string.seerr_request_movie)
                        selectSeasons ->
                            pluralStringResource(R.plurals.seerr_request_seasons, count, count)
                        else -> stringResource(R.string.seerr_request_series)
                    }
                Button(
                    onClick = { confirm = true },
                    enabled = !state.busy && (!selectSeasons || count > 0),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 51.dp),
                ) {
                    Text(label)
                }
            } else if (state.detailReady && title.kind == "tv" && title.status !in listOf(5, 6)) {
                Text(
                    stringResource(R.string.seerr_request_unavailable),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.detailReady) SeerrMetadata(title, connection, viewModel)
        }
    }
    if (confirm) {
        var quality by remember { mutableStateOf<SeerrQuality?>(null) }
        var profile by remember { mutableStateOf<Int?>(null) }
        var qualityLoading by remember { mutableStateOf(true) }
        var qualityFailed by remember { mutableStateOf(false) }
        LaunchedEffect(viewModel, connection, title) {
            try {
                quality = viewModel.quality(connection, title)
            } catch (_: IOException) {
                qualityFailed = true
            } finally {
                qualityLoading = false
            }
        }
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.seerr_confirm_title, title.name)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (title.kind == "tv")
                        Text(
                            if (selectSeasons) selectedNames.joinToString(", ")
                            else stringResource(R.string.seerr_all_seasons),
                        )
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
                        confirm = false
                        viewModel.submit(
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
                TextButton(onClick = { confirm = false }) {
                    Text(stringResource(R.string.seerr_cancel))
                }
            },
        )
    }
}

@Composable
internal fun SeerrQualityPicker(
    quality: SeerrQuality,
    selected: Int?,
    choose: (Int?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val default = quality.profiles.firstOrNull { it.id == quality.defaultProfileId }
    val defaultLabel =
        default?.let { stringResource(R.string.seerr_quality_default_named, it.name) }
            ?: stringResource(R.string.seerr_quality_default)
    val label = quality.profiles.firstOrNull { it.id == selected }?.name ?: defaultLabel
    Text(
        stringResource(R.string.seerr_quality_profile),
        style = MaterialTheme.typography.labelLarge,
    )
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(label)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(defaultLabel) },
                onClick = {
                    choose(null)
                    expanded = false
                },
            )
            quality.profiles
                .filter { it.id != default?.id }
                .forEach { profile ->
                    DropdownMenuItem(
                        text = { Text(profile.name) },
                        onClick = {
                            choose(profile.id)
                            expanded = false
                        },
                    )
                }
        }
    }
}

@Composable
internal fun SeerrArt(
    source: String?,
    modifier: Modifier,
    fallback: String? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    var failed by remember(source, fallback) { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF342544), Color(0xFF1E233A))))) {
        Icon(
            painterResource(R.drawable.ic_studio_compass),
            null,
            Modifier.align(Alignment.Center).size(35.dp),
            tint = ProjectorLime.copy(alpha = 0.44f),
        )
        AsyncImage(
            coil3.request.ImageRequest.Builder(context)
                .data(if (failed) fallback else source)
                .size(1280)
                .allowHardware(false)
                .crossfade(false)
                .build(),
            onError = { if (fallback != null && !failed) failed = true },
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        content()
    }
}

@Composable
private fun SeerrProgress() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(
            stringResource(R.string.seerr_loading),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SeerrError(message: String, retry: (() -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error)
        if (retry != null)
            TextButton(onClick = retry) { Text(stringResource(R.string.seerr_retry)) }
    }
}

@Composable
internal fun seerrMeta(title: SeerrTitle): String =
    listOf(
            stringResource(
                if (title.kind == "movie") R.string.seerr_movie else R.string.seerr_show,
            ),
            title.year,
        )
        .filter(String::isNotBlank)
        .joinToString(" · ")

@Composable
internal fun seasonName(number: Int): String =
    if (number == 0) stringResource(R.string.seerr_specials)
    else stringResource(R.string.seerr_season, number)

internal fun Int.mediaLabel(): Int? =
    when (this) {
        2 -> R.string.seerr_requested
        3 -> R.string.seerr_processing
        4 -> R.string.seerr_partial
        5 -> R.string.seerr_available
        6 -> R.string.seerr_blocked
        else -> null
    }

internal fun Int.requestLabel(): Int =
    when (this) {
        1 -> R.string.seerr_pending
        2 -> R.string.seerr_approved
        3 -> R.string.seerr_declined
        4 -> R.string.seerr_failed
        5 -> R.string.seerr_completed
        else -> R.string.seerr_requested
    }

private fun SeerrFeed.label(): Int =
    when (this) {
        SeerrFeed.Trending -> R.string.seerr_trending
        SeerrFeed.Movies -> R.string.seerr_movies
        SeerrFeed.Shows -> R.string.seerr_shows
        SeerrFeed.Requests -> R.string.seerr_requests
    }
