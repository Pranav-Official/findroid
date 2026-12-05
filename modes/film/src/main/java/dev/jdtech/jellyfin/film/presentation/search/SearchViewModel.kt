package dev.jdtech.jellyfin.film.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.repository.JellyfinRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltViewModel
class SearchViewModel @Inject constructor(private val repository: JellyfinRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state = _state.asStateFlow()

    var currentJob: Job? = null

    private fun search(query: String) {
        // distinctUntilChanged: ignore repeated searches for the query that is
        // already displayed, unless the previous attempt errored.
        val current = _state.value
        if (query == current.query && !current.error && !current.loading) {
            return
        }
        currentJob?.cancel()
        currentJob = viewModelScope.launch {
            try {
                if (query.length < MIN_QUERY_LENGTH) {
                    val empty = SearchState(items = emptyList(), loading = false, query = query)
                    if (empty != _state.value) {
                        _state.emit(empty)
                    }
                    return@launch
                }

                _state.emit(SearchState(loading = true, query = query))
                val items = repository.getSearchItems(query)

                val previous = _state.value
                // Avoid rebuilding the state from scratch when nothing changed.
                if (previous.items != items || previous.query != query || previous.loading) {
                    _state.emit(SearchState(items = items, loading = false, query = query))
                }
            } catch (_: CancellationException) {} catch (e: Exception) {
                Timber.e(e)
                _state.emit(SearchState(query = query, error = true))
            }
        }
    }

    fun onAction(action: SearchAction) {
        when (action) {
            is SearchAction.Search -> {
                search(query = action.query)
            }
            else -> Unit
        }
    }

    companion object {
        const val MIN_QUERY_LENGTH = 2
    }
}
