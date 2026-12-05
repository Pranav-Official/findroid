package dev.jdtech.jellyfin.film.presentation.show

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItemPerson
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.PersonKind

@HiltViewModel
class ShowViewModel @Inject constructor(private val repository: JellyfinRepository) : ViewModel() {
    private val _state = MutableStateFlow(ShowState())
    val state = _state.asStateFlow()

    lateinit var showId: UUID

    fun loadShow(showId: UUID) {
        this.showId = showId
        viewModelScope.launch {
            try {
                val (show, nextUp, seasons) =
                    coroutineScope {
                        val showDeferred = async { repository.getShow(showId) }
                        val show = showDeferred.await()
                        val nextUpDeferred = async { getNextUp(showId) }
                        val seasonsDeferred = async { repository.getSeasons(showId) }
                        Triple(show, nextUpDeferred.await(), seasonsDeferred.await())
                    }
                val (actors, director, writers) =
                    coroutineScope {
                        val actorsDeferred = async { getActors(show) }
                        val directorDeferred = async { getDirector(show) }
                        val writersDeferred = async { getWriters(show) }
                        Triple(actorsDeferred.await(), directorDeferred.await(), writersDeferred.await())
                    }
                _state.emit(
                    _state.value.copy(
                        show = show,
                        nextUp = nextUp,
                        seasons = seasons,
                        actors = actors,
                        director = director,
                        writers = writers,
                    ),
                )
            } catch (e: Exception) {
                _state.emit(_state.value.copy(error = e))
            }
        }
    }

    private suspend fun getNextUp(showId: UUID): FindroidEpisode? {
        val nextUpItems = repository.getNextUp(showId)
        return nextUpItems.getOrNull(0)
    }

    private suspend fun getActors(item: FindroidShow): List<FindroidItemPerson> {
        return withContext(Dispatchers.Default) {
            item.people
                .filter { it.type == PersonKind.ACTOR }
                // Jellyfin 12+ returns a person once per role, keep one card per role
                .distinctBy { it.id to it.role }
        }
    }

    private suspend fun getDirector(item: FindroidShow): FindroidItemPerson? {
        return withContext(Dispatchers.Default) {
            item.people.firstOrNull { it.type == PersonKind.DIRECTOR }
        }
    }

    private suspend fun getWriters(item: FindroidShow): List<FindroidItemPerson> {
        return withContext(Dispatchers.Default) {
            item.people.filter { it.type == PersonKind.WRITER }.distinctBy { it.id }
        }
    }

    private fun markPlayed(played: Boolean, call: suspend () -> Unit) {
        viewModelScope.launch {
            val previous = _state.value.show
            if (previous != null) {
                _state.update { it.copy(show = previous.copy(played = played)) }
            }
            try {
                call()
                if (previous == null) {
                    loadShow(showId)
                }
            } catch (e: Exception) {
                _state.emit(_state.value.copy(show = previous, error = e))
            }
        }
    }

    private fun markFavorite(favorite: Boolean, call: suspend () -> Unit) {
        viewModelScope.launch {
            val previous = _state.value.show
            if (previous != null) {
                _state.update { it.copy(show = previous.copy(favorite = favorite)) }
            }
            try {
                call()
                if (previous == null) {
                    loadShow(showId)
                }
            } catch (e: Exception) {
                _state.emit(_state.value.copy(show = previous, error = e))
            }
        }
    }

    fun onAction(action: ShowAction) {
        when (action) {
            is ShowAction.MarkAsPlayed -> {
                markPlayed(true) { repository.markAsPlayed(showId) }
            }
            is ShowAction.UnmarkAsPlayed -> {
                markPlayed(false) { repository.markAsUnplayed(showId) }
            }
            is ShowAction.MarkAsFavorite -> {
                markFavorite(true) { repository.markAsFavorite(showId) }
            }
            is ShowAction.UnmarkAsFavorite -> {
                markFavorite(false) { repository.unmarkAsFavorite(showId) }
            }
            else -> Unit
        }
    }
}
