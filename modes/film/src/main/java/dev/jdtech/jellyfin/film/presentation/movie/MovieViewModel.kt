package dev.jdtech.jellyfin.film.presentation.movie

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.domain.VideoMetadataParser
import dev.jdtech.jellyfin.models.FindroidItemPerson
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.VideoMetadata
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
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
class MovieViewModel
@Inject
constructor(
    private val repository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val videoMetadataParser: VideoMetadataParser,
) : ViewModel() {
    private val _state = MutableStateFlow(MovieState())
    val state = _state.asStateFlow()

    lateinit var movieId: UUID

    fun loadMovie(movieId: UUID) {
        this.movieId = movieId
        viewModelScope.launch {
            try {
                val movie = repository.getMovie(movieId)
                val (videoMetadata, actors, director, writers) =
                    coroutineScope {
                        val videoMetadataDeferred =
                            async { videoMetadataParser.parse(movie.sources.first()) }
                        val actorsDeferred = async { getActors(movie) }
                        val directorDeferred = async { getDirector(movie) }
                        val writersDeferred = async { getWriters(movie) }
                        LoadResult(
                            videoMetadataDeferred.await(),
                            actorsDeferred.await(),
                            directorDeferred.await(),
                            writersDeferred.await(),
                        )
                    }
                val displayExtraInfo = appPreferences.getValue(appPreferences.displayExtraInfo)
                _state.emit(
                    _state.value.copy(
                        movie = movie,
                        videoMetadata = videoMetadata,
                        actors = actors,
                        director = director,
                        writers = writers,
                        displayExtraInfo = displayExtraInfo,
                    ),
                )
            } catch (e: Exception) {
                _state.emit(_state.value.copy(error = e))
            }
        }
    }

    private data class LoadResult(
        val videoMetadata: VideoMetadata,
        val actors: List<FindroidItemPerson>,
        val director: FindroidItemPerson?,
        val writers: List<FindroidItemPerson>,
    )

    private suspend fun getActors(item: FindroidMovie): List<FindroidItemPerson> {
        return withContext(Dispatchers.Default) {
            item.people
                .filter { it.type == PersonKind.ACTOR }
                // Jellyfin 12+ returns a person once per role, keep one card per role
                .distinctBy { it.id to it.role }
        }
    }

    private suspend fun getDirector(item: FindroidMovie): FindroidItemPerson? {
        return withContext(Dispatchers.Default) {
            item.people.firstOrNull { it.type == PersonKind.DIRECTOR }
        }
    }

    private suspend fun getWriters(item: FindroidMovie): List<FindroidItemPerson> {
        return withContext(Dispatchers.Default) {
            item.people.filter { it.type == PersonKind.WRITER }.distinctBy { it.id }
        }
    }

    private fun markPlayed(played: Boolean, call: suspend () -> Unit) {
        viewModelScope.launch {
            val previous = _state.value.movie
            if (previous != null) {
                _state.update { it.copy(movie = previous.copy(played = played)) }
            }
            try {
                call()
                if (previous == null) {
                    loadMovie(movieId)
                }
            } catch (e: Exception) {
                _state.emit(_state.value.copy(movie = previous, error = e))
            }
        }
    }

    private fun markFavorite(favorite: Boolean, call: suspend () -> Unit) {
        viewModelScope.launch {
            val previous = _state.value.movie
            if (previous != null) {
                _state.update { it.copy(movie = previous.copy(favorite = favorite)) }
            }
            try {
                call()
                if (previous == null) {
                    loadMovie(movieId)
                }
            } catch (e: Exception) {
                _state.emit(_state.value.copy(movie = previous, error = e))
            }
        }
    }

    fun onAction(action: MovieAction) {
        when (action) {
            is MovieAction.MarkAsPlayed -> {
                markPlayed(true) { repository.markAsPlayed(movieId) }
            }
            is MovieAction.UnmarkAsPlayed -> {
                markPlayed(false) { repository.markAsUnplayed(movieId) }
            }
            is MovieAction.MarkAsFavorite -> {
                markFavorite(true) { repository.markAsFavorite(movieId) }
            }
            is MovieAction.UnmarkAsFavorite -> {
                markFavorite(false) { repository.unmarkAsFavorite(movieId) }
            }
            else -> Unit
        }
    }
}
