package dev.jdtech.jellyfin.presentation.seerr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class SeerrState(
    val ready: Boolean = false,
    val connection: SeerrConnection? = null,
    val configuring: Boolean = false,
    val feed: SeerrFeed = SeerrFeed.Trending,
    val query: String = "",
    val filters: Map<SeerrFeed, Map<String, String>> = emptyMap(),
    val titles: List<SeerrTitle> = emptyList(),
    val requests: List<SeerrRequest> = emptyList(),
    val more: Boolean = false,
    val busy: Boolean = false,
    val error: String = "",
    val selected: SeerrTitle? = null,
    val detailReady: Boolean = false,
    val selectedSeasons: Set<Int> = emptySet(),
    val receipt: Int? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
internal class SeerrViewModel
@Inject
constructor(
    private val client: SeerrClient,
    preferences: AppPreferences,
    database: ServerDatabaseDao,
) : ViewModel(), SeerrMetadataHost {
    private val _state = MutableStateFlow(SeerrState())
    val state = _state.asStateFlow()
    private var profile: String? = null
    private var job: Job? = null
    private val detailHistory = mutableListOf<SeerrTitle>()
    private var nextPage = 1
    private var requestOffset = 0

    init {
        viewModelScope.launch {
            preferences
                .observe(preferences.currentServer)
                .flatMapLatest { server ->
                    if (server == null) flowOf(null)
                    else
                        database.observeServerCurrentUserId(server).map { user ->
                            user?.let { "$server/$user" }
                        }
                }
                .collect { key ->
                    if (profile == key && _state.value.ready) return@collect
                    job?.cancel()
                    detailHistory.clear()
                    profile = key
                    val connection = if (key != null) client.saved(key) else null
                    _state.value = SeerrState(ready = true, connection = connection)
                    load()
                }
        }
        viewModelScope.launch {
            client.changes.collect { changedProfile ->
                if (changedProfile == profile) {
                    job?.cancel()
                    detailHistory.clear()
                    _state.value =
                        SeerrState(ready = true, connection = client.saved(changedProfile))
                    load()
                }
            }
        }
    }

    fun configure(open: Boolean) {
        detailHistory.clear()
        job?.cancel()
        _state.update {
            it.copy(configuring = open, busy = false, error = "", selected = null, receipt = null)
        }
        if (!open) load()
    }

    fun connect(
        address: String,
        account: String,
        password: String,
        local: Boolean,
        follow: Boolean,
        port: Int,
    ) {
        val key = profile ?: return
        if (_state.value.busy) return
        run {
            val connection = client.connect(key, address, account, password, local, follow, port)
            _state.value = SeerrState(ready = true, connection = connection)
            load()
        }
    }

    fun configureAddress(follow: Boolean, port: Int, address: String) {
        val key = profile ?: return
        run {
            val connection = client.configure(key, follow, port, address)
            _state.update { it.copy(connection = connection, configuring = false) }
            load()
        }
    }

    fun disconnect() {
        detailHistory.clear()
        val key = profile ?: return
        val connection = _state.value.connection ?: return
        run {
            client.disconnect(key, connection)
            _state.value = SeerrState(ready = true)
        }
    }

    fun applyFilters(filters: Map<String, String>) {
        _state.update { it.copy(filters = it.filters + (it.feed to filters), query = "") }
        load()
    }

    suspend fun filterOptions(
        connection: SeerrConnection,
        kind: String,
        section: String,
        query: String = "",
        region: String = "US",
    ) = client.filterOptions(connection, kind, section, query, region)

    fun selectFeed(feed: SeerrFeed) {
        _state.update { it.copy(feed = feed, query = "") }
        load()
    }

    fun search(query: String) {
        _state.update {
            it.copy(
                query = query.trim(),
                feed = if (it.feed == SeerrFeed.Requests) SeerrFeed.Trending else it.feed,
            )
        }
        load()
    }

    fun load(append: Boolean = false) {
        val current = _state.value
        val connection = current.connection ?: return
        if (append && (current.busy || !current.more)) return
        if (!append) {
            nextPage = 1
            requestOffset = 0
            _state.update { it.copy(titles = emptyList(), requests = emptyList(), more = false) }
        }
        run {
            if (current.feed == SeerrFeed.Requests) {
                val page = client.requests(connection, requestOffset)
                requestOffset += page.consumed
                _state.update {
                    it.copy(
                        requests = (it.requests + page.results).distinctBy(SeerrRequest::id),
                        more = page.more && page.consumed > 0,
                    )
                }
            } else {
                val page =
                    client.browse(
                        connection,
                        current.feed,
                        current.query,
                        nextPage,
                        current.filters[current.feed].orEmpty(),
                    )
                nextPage++
                _state.update {
                    it.copy(
                        titles = (it.titles + page.results).distinctBy { title -> Pair(title.kind, title.id) },
                        more = page.more,
                    )
                }
            }
        }
    }

    override suspend fun details(
        connection: SeerrConnection,
        kind: String,
        id: Int,
        section: String,
        number: Int,
        page: Int,
    ) = client.details(connection, kind, id, section, number, page)

    override fun open(title: SeerrTitle) {
        val current = _state.value.selected
        if (current?.key == title.key || _state.value.connection == null) return
        val previous = detailHistory.indexOfFirst { it.key == title.key }
        if (previous >= 0) {
            val restored = detailHistory[previous]
            detailHistory.subList(previous, detailHistory.size).clear()
            showDetails(restored)
        } else {
            current?.let(detailHistory::add)
            showDetails(title)
        }
    }

    private fun showDetails(title: SeerrTitle) {
        val connection = _state.value.connection ?: return
        _state.update {
            it.copy(
                selected = title,
                detailReady = false,
                selectedSeasons = emptySet(),
                receipt = null,
            )
        }
        run {
            val details = client.title(connection, title.kind, title.id)
            _state.update {
                it.copy(
                    selected = details,
                    detailReady = true,
                    selectedSeasons =
                        details.seasons
                            .filter { season -> season.status !in 2..5 }
                            .map(SeerrSeason::number)
                            .toSet(),
                )
            }
        }
    }

    fun closeTitle() {
        if (_state.value.busy && _state.value.detailReady) return
        if (detailHistory.isNotEmpty()) {
            showDetails(detailHistory.removeAt(detailHistory.lastIndex))
        } else {
            closeDetails()
        }
    }

    fun closeDetails() {
        job?.cancel()
        detailHistory.clear()
        val sent = _state.value.receipt != null
        _state.update { it.copy(selected = null, receipt = null, error = "", busy = false) }
        if (sent) load()
    }

    fun viewRequests() {
        detailHistory.clear()
        _state.update { it.copy(selected = null, receipt = null) }
        selectFeed(SeerrFeed.Requests)
    }

    fun toggleSeason(number: Int) {
        _state.update {
            val selected = it.selectedSeasons
            it.copy(
                selectedSeasons = if (number in selected) selected - number else selected + number,
            )
        }
    }

    suspend fun quality(connection: SeerrConnection, title: SeerrTitle): SeerrQuality? =
        client.quality(connection, title)

    fun submit(quality: SeerrQualityChoice?) {
        val current = _state.value
        val connection = current.connection ?: return
        val title = current.selected ?: return
        if (current.busy || !current.detailReady || current.receipt != null || !title.canRequest())
            return
        run {
            val receipt =
                client.request(connection, title, current.selectedSeasons.sorted(), quality)
            _state.update { it.copy(receipt = receipt) }
        }
    }

    private fun run(action: suspend () -> Unit) {
        job?.cancel()
        _state.update { it.copy(busy = true, error = "") }
        job = viewModelScope.launch {
            try {
                action()
                ensureActive()
                _state.update { it.copy(busy = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(busy = false, error = error.message ?: "Could not reach Seerr.")
                }
            }
        }
    }
}
