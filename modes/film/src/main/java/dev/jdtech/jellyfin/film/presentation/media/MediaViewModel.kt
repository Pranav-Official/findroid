package dev.jdtech.jellyfin.film.presentation.media

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.repository.JellyfinRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

@HiltViewModel
class MediaViewModel @Inject constructor(private val repository: JellyfinRepository) : ViewModel() {
    private val _state = MutableStateFlow(MediaState())
    val state = _state.asStateFlow()

    private var loadJob: Job? = null
    private var exploreEnabled = false

    fun loadData(explore: Boolean = exploreEnabled) {
        exploreEnabled = explore
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.emit(_state.value.copy(isLoading = true, error = null))
            try {
                supervisorScope {
                    val librariesDeferred = async { repository.getLibraries() }
                    val shelvesDeferred =
                        if (explore) async { repository.getCuratedLibraryShelves() } else null
                    val libraries = librariesDeferred.await()
                    _state.emit(_state.value.copy(libraries = libraries))
                    if (shelvesDeferred != null) {
                        _state.emit(_state.value.copy(curatedShelves = shelvesDeferred.await()))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.emit(_state.value.copy(error = e))
            }
            _state.emit(_state.value.copy(isLoading = false))
        }
    }

    fun onAction(action: MediaAction) {
        when (action) {
            is MediaAction.OnRetryClick -> {
                loadData()
            }
            else -> Unit
        }
    }
}
