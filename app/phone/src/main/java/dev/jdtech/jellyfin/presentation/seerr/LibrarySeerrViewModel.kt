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

internal data class LibrarySeerrTarget(
    val kind: String,
    val tmdbId: Int?,
    val name: String,
    val year: Int?,
)

internal data class LibrarySeerrState(
    val connected: Boolean = false,
    val connection: SeerrConnection? = null,
    val title: SeerrTitle? = null,
    val loading: Boolean = false,
    val error: String = "",
    val sending: Boolean = false,
    val receipt: Int? = null,
    val requestError: String = "",
    val preview: SeerrTitle? = null,
    val previewReady: Boolean = false,
    val previewBusy: Boolean = false,
    val previewError: String = "",
    val previewSeasons: Set<Int> = emptySet(),
    val previewReceipt: Int? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
internal class LibrarySeerrViewModel
@Inject
constructor(
    private val client: SeerrClient,
    preferences: AppPreferences,
    database: ServerDatabaseDao,
) : ViewModel(), SeerrMetadataHost {
    private val _state = MutableStateFlow(LibrarySeerrState())
    val state = _state.asStateFlow()

    private var profile: String? = null
    private var profileLoaded = false
    private var target: LibrarySeerrTarget? = null
    private var loadJob: Job? = null
    private var requestJob: Job? = null
    private var previewJob: Job? = null
    private val previewHistory = mutableListOf<SeerrTitle>()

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
                    if (profileLoaded && profile == key) return@collect
                    profileLoaded = true
                    profile = key
                    val connection = if (key != null) client.saved(key) else null
                    loadJob?.cancel()
                    requestJob?.cancel()
                    previewJob?.cancel()
                    previewHistory.clear()
                    _state.value =
                        LibrarySeerrState(connected = connection != null, connection = connection)
                    if (connection != null && target != null) {
                        resolve(connection, target!!)
                    }
                }
        }
    }

    fun bind(kind: String, tmdbId: Int?, name: String, year: Int?) {
        val next = LibrarySeerrTarget(kind, tmdbId, name, year)
        if (target == next && (_state.value.title != null || _state.value.loading)) return
        target = next
        val connection = _state.value.connection
        if (profileLoaded && connection != null) {
            resolve(connection, next)
        }
    }

    fun retry() {
        val connection = _state.value.connection ?: return
        val current = target ?: return
        resolve(connection, current)
    }

    private fun resolve(connection: SeerrConnection, target: LibrarySeerrTarget) {
        loadJob?.cancel()
        _state.update {
            it.copy(
                connected = true,
                connection = connection,
                loading = true,
                error = "",
                requestError = "",
                receipt = null,
            )
        }
        loadJob = viewModelScope.launch {
            try {
                val resolved =
                    client.resolveTitle(
                        connection = connection,
                        kind = target.kind,
                        tmdbId = target.tmdbId,
                        name = target.name,
                        year = target.year,
                    )
                ensureActive()
                _state.update { it.copy(title = resolved, loading = false, error = "") }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(loading = false, error = error.message ?: "Could not reach Seerr.")
                }
            }
        }
    }

    suspend fun quality(connection: SeerrConnection, title: SeerrTitle): SeerrQuality? =
        client.quality(connection, title)

    override suspend fun details(
        connection: SeerrConnection,
        kind: String,
        id: Int,
        section: String,
        number: Int,
        page: Int,
    ) = client.details(connection, kind, id, section, number, page)

    fun requestSeasons(seasons: List<Int>, quality: SeerrQualityChoice?) {
        val current = _state.value
        val connection = current.connection ?: return
        val title = current.title ?: return
        if (current.sending) return
        requestJob?.cancel()
        _state.update { it.copy(sending = true, requestError = "", receipt = null) }
        requestJob = viewModelScope.launch {
            try {
                val sorted = seasons.sorted()
                val receipt = client.request(connection, title, sorted, quality)
                val updated =
                    runCatching { client.title(connection, title.kind, title.id) }.getOrNull()
                ensureActive()
                _state.update {
                    it.copy(
                        sending = false,
                        receipt = receipt,
                        title = updated ?: it.title,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        sending = false,
                        requestError = error.message ?: "Could not send request to Seerr.",
                    )
                }
            }
        }
    }

    override fun open(title: SeerrTitle) {
        val connection = _state.value.connection ?: return
        _state.value.preview?.takeIf { it.key != title.key }?.let(previewHistory::add)
        previewJob?.cancel()
        _state.update {
            it.copy(
                preview = title,
                previewReady = false,
                previewBusy = true,
                previewError = "",
                previewSeasons = emptySet(),
                previewReceipt = null,
            )
        }
        previewJob = viewModelScope.launch {
            try {
                val details = client.title(connection, title.kind, title.id)
                ensureActive()
                _state.update {
                    it.copy(
                        preview = details,
                        previewReady = true,
                        previewBusy = false,
                        previewSeasons =
                            details.seasons
                                .filter { season -> season.status !in 2..5 }
                                .map(SeerrSeason::number)
                                .toSet(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        previewBusy = false,
                        previewError = error.message ?: "Could not reach Seerr.",
                    )
                }
            }
        }
    }

    fun closePreview() {
        if (_state.value.previewBusy && _state.value.previewReady) return
        previewJob?.cancel()
        val previous = previewHistory.removeLastOrNull()
        _state.update {
            it.copy(
                preview = null,
                previewReady = false,
                previewBusy = false,
                previewError = "",
                previewReceipt = null,
            )
        }
        if (previous != null) open(previous)
    }

    fun togglePreviewSeason(number: Int) {
        _state.update {
            val selected = it.previewSeasons
            it.copy(
                previewSeasons = if (number in selected) selected - number else selected + number,
            )
        }
    }

    fun submitPreviewRequest(quality: SeerrQualityChoice?) {
        val current = _state.value
        val connection = current.connection ?: return
        val title = current.preview ?: return
        if (current.previewBusy || !current.previewReady || current.previewReceipt != null || !title.canRequest()) {
            return
        }
        previewJob?.cancel()
        _state.update { it.copy(previewBusy = true, previewError = "") }
        previewJob = viewModelScope.launch {
            try {
                val receipt =
                    client.request(connection, title, current.previewSeasons.sorted(), quality)
                val updated =
                    runCatching { client.title(connection, title.kind, title.id) }.getOrNull()
                ensureActive()
                _state.update {
                    it.copy(
                        previewBusy = false,
                        previewReceipt = receipt,
                        preview = updated ?: it.preview,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        previewBusy = false,
                        previewError = error.message ?: "Could not send request to Seerr.",
                    )
                }
            }
        }
    }
}
