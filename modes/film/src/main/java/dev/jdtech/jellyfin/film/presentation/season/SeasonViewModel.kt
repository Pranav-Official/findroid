package dev.jdtech.jellyfin.film.presentation.season

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jellyfin.sdk.model.api.ItemFields

@HiltViewModel
class SeasonViewModel @Inject constructor(private val repository: JellyfinRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(SeasonState())
    val state = _state.asStateFlow()

    lateinit var seasonId: UUID

    fun loadSeason(seasonId: UUID) {
        this.seasonId = seasonId
        viewModelScope.launch {
            try {
                // The episodes request needs the season's seriesId, so these two
                // requests are dependent and must stay sequential.
                val season = repository.getSeason(seasonId)
                val episodes =
                    repository.getEpisodes(
                        seriesId = season.seriesId,
                        seasonId = seasonId,
                        fields = listOf(ItemFields.OVERVIEW),
                    )
                _state.emit(_state.value.copy(season = season, episodes = episodes))
            } catch (e: Exception) {
                _state.emit(_state.value.copy(error = e))
            }
        }
    }

    private fun markPlayed(played: Boolean, call: suspend () -> Unit) {
        viewModelScope.launch {
            val previousSeason = _state.value.season
            val previousEpisodes = _state.value.episodes
            if (previousSeason != null) {
                _state.update {
                    it.copy(
                        season = previousSeason.copy(played = played),
                        // Marking a season (un)played applies to its episodes as well.
                        episodes = previousEpisodes.map { episode -> episode.copy(played = played) },
                    )
                }
            }
            try {
                call()
                if (previousSeason == null) {
                    loadSeason(seasonId)
                }
            } catch (e: Exception) {
                _state.emit(
                    _state.value.copy(
                        season = previousSeason,
                        episodes = previousEpisodes,
                        error = e,
                    ),
                )
            }
        }
    }

    private fun markFavorite(favorite: Boolean, call: suspend () -> Unit) {
        viewModelScope.launch {
            val previousSeason = _state.value.season
            if (previousSeason != null) {
                _state.update { it.copy(season = previousSeason.copy(favorite = favorite)) }
            }
            try {
                call()
                if (previousSeason == null) {
                    loadSeason(seasonId)
                }
            } catch (e: Exception) {
                _state.emit(_state.value.copy(season = previousSeason, error = e))
            }
        }
    }

    fun onAction(action: SeasonAction) {
        when (action) {
            is SeasonAction.MarkAsPlayed -> {
                markPlayed(true) { repository.markAsPlayed(seasonId) }
            }
            is SeasonAction.UnmarkAsPlayed -> {
                markPlayed(false) { repository.markAsUnplayed(seasonId) }
            }
            is SeasonAction.MarkAsFavorite -> {
                markFavorite(true) { repository.markAsFavorite(seasonId) }
            }
            is SeasonAction.UnmarkAsFavorite -> {
                markFavorite(false) { repository.unmarkAsFavorite(seasonId) }
            }
            else -> Unit
        }
    }
}
