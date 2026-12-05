package dev.jdtech.jellyfin.film.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.film.R as FilmR
import dev.jdtech.jellyfin.models.CollectionType
import dev.jdtech.jellyfin.models.HomeItem
import dev.jdtech.jellyfin.models.HomeSection
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.utils.toView
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import timber.log.Timber

@HiltViewModel
class HomeViewModel
@Inject
constructor(
    val repository: JellyfinRepository,
    val appPreferences: AppPreferences,
    val database: ServerDatabaseDao,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state = _state.asStateFlow()

    private val uuidSuggestions = UUID.fromString("31e47044-9b79-4bb0-99d0-0e477ed65420")
    private val uuidContinueWatching =
        UUID(4937169328197226115, -4704919157662094443) // 44845958-8326-4e83-beb4-c4f42e9eeb95
    private val uuidNextUp =
        UUID(1783371395749072194, -6164625418200444295) // 18bfced5-f237-4d42-aa72-d9d7fed19279

    private val uiTextContinueWatching = UiText.StringResource(FilmR.string.continue_watching)
    private val uiTextNextUp = UiText.StringResource(FilmR.string.next_up)

    private var loadJob: Job? = null

    suspend fun loadWatchLater(ids: List<UUID>) = repository.getItemsByIds(ids)

    fun loadData() {
        Timber.d("Loading data")
        loadJob?.cancel()
        loadJob =
            viewModelScope.launch {
                _state.update { it.copy(isLoading = true, error = null) }
                try {
                    val server =
                        appPreferences.getValue(appPreferences.currentServer)?.let {
                            database.getServer(it)
                        }
                    val baseState =
                        _state.value.let { previous ->
                            if (
                                previous.server?.id != server?.id ||
                                    previous.server?.currentUserId != server?.currentUserId
                            ) {
                                HomeState(server = server, isLoading = true)
                            } else {
                                previous.copy(isLoading = true, error = null)
                            }
                        }
                    val (suggestions, resume, nextUp, views, error) =
                        coroutineScope {
                            val suggestionsDeferred = async { loadSection { loadSuggestions() } }
                            val resumeDeferred = async { loadSection { loadResumeItems() } }
                            val nextUpDeferred = async { loadSection { loadNextUpItems() } }
                            val viewsDeferred = async { loadSection { loadViews() } }
                            awaitAll(
                                suggestionsDeferred,
                                resumeDeferred,
                                nextUpDeferred,
                                viewsDeferred,
                            )
                            SectionResults(
                                suggestions = suggestionsDeferred.await(),
                                resume = resumeDeferred.await(),
                                nextUp = nextUpDeferred.await(),
                                views = viewsDeferred.await(),
                                error =
                                    listOf(
                                        suggestionsDeferred,
                                        resumeDeferred,
                                        nextUpDeferred,
                                        viewsDeferred,
                                    ).mapNotNull { it.await().error }
                                        .firstOrNull(),
                            )
                        }
                    _state.emit(
                        baseState.copy(
                            suggestionsSection =
                                if (suggestions.error == null) {
                                    suggestions.value
                                } else {
                                    baseState.suggestionsSection
                                },
                            resumeSection =
                                if (resume.error == null) resume.value
                                else baseState.resumeSection,
                            nextUpSection =
                                if (nextUp.error == null) nextUp.value
                                else baseState.nextUpSection,
                            views = if (views.error == null) views.value.orEmpty() else baseState.views,
                            isLoading = false,
                            error = error,
                        ),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.emit(_state.value.copy(isLoading = false, error = e))
                }
            }
    }

    private data class SectionResult<T>(val value: T?, val error: Exception?)

    private data class SectionResults(
        val suggestions: SectionResult<HomeItem.Suggestions?>,
        val resume: SectionResult<HomeItem.Section?>,
        val nextUp: SectionResult<HomeItem.Section?>,
        val views: SectionResult<List<HomeItem.ViewItem>>,
        val error: Exception?,
    )

    private suspend fun <T> loadSection(load: suspend () -> T): SectionResult<T> {
        return try {
            SectionResult(load(), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SectionResult(null, e)
        }
    }

    private suspend fun loadSuggestions(): HomeItem.Suggestions? {
        Timber.d("Loading suggestions")
        if (!appPreferences.getValue(appPreferences.homeSuggestions)) {
            return null
        }

        val items = repository.getSuggestions()

        return if (items.isEmpty()) {
            null
        } else {
            HomeItem.Suggestions(id = uuidSuggestions, items = items)
        }
    }

    private suspend fun loadResumeItems(): HomeItem.Section? {
        Timber.d("Loading resume items")
        if (!appPreferences.getValue(appPreferences.homeContinueWatching)) {
            return null
        }

        val resumeItems = repository.getResumeItems()

        return if (resumeItems.isEmpty()) {
            null
        } else {
            HomeItem.Section(
                HomeSection(uuidContinueWatching, uiTextContinueWatching, resumeItems),
            )
        }
    }

    private suspend fun loadNextUpItems(): HomeItem.Section? {
        Timber.d("Loading next up items")
        if (!appPreferences.getValue(appPreferences.homeNextUp)) {
            return null
        }

        val nextUpItems = repository.getNextUp()

        return if (nextUpItems.isEmpty()) {
            null
        } else {
            HomeItem.Section(HomeSection(uuidNextUp, uiTextNextUp, nextUpItems))
        }
    }

    private suspend fun loadViews(): List<HomeItem.ViewItem> {
        Timber.d("Loading views")
        if (!appPreferences.getValue(appPreferences.homeLatest)) {
            return emptyList()
        }
        return coroutineScope {
            val views =
                repository
                    .getUserViews()
                    .filter { view ->
                        CollectionType.fromString(view.collectionType?.serialName) in
                            CollectionType.supported
                    }
            val semaphore = Semaphore(4)
            views
                .map { view ->
                    async {
                        semaphore.withPermit {
                            val latest = repository.getLatestMedia(view.id)
                            if (latest.isEmpty()) null else HomeItem.ViewItem(view.toView(latest))
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
        }
    }

    fun onAction(action: HomeAction) {
        when (action) {
            is HomeAction.OnRetryClick -> {
                loadData()
            }
            else -> Unit
        }
    }
}
