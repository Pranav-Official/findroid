package dev.jdtech.jellyfin.film.presentation.episode

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.film.domain.VideoMetadataParser
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItemPerson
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
class EpisodeViewModel
@Inject
constructor(
    private val repository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val videoMetadataParser: VideoMetadataParser,
) : ViewModel() {
    private val _state = MutableStateFlow(EpisodeState())
    val state = _state.asStateFlow()

    lateinit var episodeId: UUID

    fun loadEpisode(episodeId: UUID) {
        this.episodeId = episodeId
        viewModelScope.launch {
            try {
                val episode = repository.getEpisode(episodeId)
                val (videoMetadata, actors) =
                    coroutineScope {
                        val videoMetadataDeferred =
                            async { videoMetadataParser.parse(episode.sources.first()) }
                        val actorsDeferred = async { getActors(episode) }
                        Pair(videoMetadataDeferred.await(), actorsDeferred.await())
                    }
                val displayExtraInfo = appPreferences.getValue(appPreferences.displayExtraInfo)
                _state.emit(
                    _state.value.copy(
                        episode = episode,
                        videoMetadata = videoMetadata,
                        actors = actors,
                        displayExtraInfo = displayExtraInfo,
                    ),
                )
            } catch (e: Exception) {
                _state.emit(_state.value.copy(error = e))
            }
        }
    }

    private suspend fun getActors(item: FindroidEpisode): List<FindroidItemPerson> {
        return withContext(Dispatchers.Default) {
            item.people
                .filter { it.type == PersonKind.ACTOR }
                // Jellyfin 12+ returns a person once per role, keep one card per role
                .distinctBy { it.id to it.role }
        }
    }

    private fun markPlayed(played: Boolean, call: suspend () -> Unit) {
        viewModelScope.launch {
            val previous = _state.value.episode
            if (previous != null) {
                _state.update { it.copy(episode = previous.copy(played = played)) }
            }
            try {
                call()
                if (previous == null) {
                    loadEpisode(episodeId)
                }
            } catch (e: Exception) {
                _state.emit(_state.value.copy(episode = previous, error = e))
            }
        }
    }

    private fun markFavorite(favorite: Boolean, call: suspend () -> Unit) {
        viewModelScope.launch {
            val previous = _state.value.episode
            if (previous != null) {
                _state.update { it.copy(episode = previous.copy(favorite = favorite)) }
            }
            try {
                call()
                if (previous == null) {
                    loadEpisode(episodeId)
                }
            } catch (e: Exception) {
                _state.emit(_state.value.copy(episode = previous, error = e))
            }
        }
    }

    fun onAction(action: EpisodeAction) {
        when (action) {
            is EpisodeAction.MarkAsPlayed -> {
                markPlayed(true) { repository.markAsPlayed(episodeId) }
            }
            is EpisodeAction.UnmarkAsPlayed -> {
                markPlayed(false) { repository.markAsUnplayed(episodeId) }
            }
            is EpisodeAction.MarkAsFavorite -> {
                markFavorite(true) { repository.markAsFavorite(episodeId) }
            }
            is EpisodeAction.UnmarkAsFavorite -> {
                markFavorite(false) { repository.unmarkAsFavorite(episodeId) }
            }
            else -> Unit
        }
    }
}
