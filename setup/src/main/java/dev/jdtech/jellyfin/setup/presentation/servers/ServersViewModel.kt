package dev.jdtech.jellyfin.setup.presentation.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.exception.InvalidStatusException

@HiltViewModel
class ServersViewModel
@Inject
constructor(private val repository: SetupRepository, private val appPreferences: AppPreferences) :
    ViewModel() {
    private val _state = MutableStateFlow(ServersState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<ServersEvent>()
    val events = eventsChannel.receiveAsFlow()

    fun loadServers() {
        viewModelScope.launch {
            val servers = repository.getServers()
            _state.update { it.copy(servers = servers) }
        }
    }

    private fun scanLibrary(serverId: String) {
        if (state.value.libraryScans[serverId] == LibraryScanStatus.REQUESTING) return
        _state.update {
            it.copy(libraryScans = it.libraryScans + (serverId to LibraryScanStatus.REQUESTING))
        }

        viewModelScope.launch {
            val status =
                try {
                    repository.scanLibrary(serverId)
                    LibraryScanStatus.REQUESTED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: InvalidStatusException) {
                    when (e.status) {
                        401,
                        403 -> LibraryScanStatus.ADMIN_REQUIRED
                        else -> LibraryScanStatus.FAILED
                    }
                } catch (_: Exception) {
                    LibraryScanStatus.FAILED
                }
            _state.update { it.copy(libraryScans = it.libraryScans + (serverId to status)) }
        }
    }

    private fun setCurrentServer(serverId: String) {
        viewModelScope.launch {
            repository.setCurrentServer(serverId)

            appPreferences.setValue(appPreferences.currentServer, serverId)

            eventsChannel.send(ServersEvent.ServerChanged)
        }
    }

    private fun deleteServer(serverId: String) {
        viewModelScope.launch {
            repository.deleteServer(serverId)
            loadServers()
        }
    }

    fun onAction(action: ServersAction) {
        when (action) {
            is ServersAction.OnServerClick -> {
                setCurrentServer(action.serverId)
            }
            is ServersAction.ScanLibrary -> {
                scanLibrary(action.serverId)
            }
            is ServersAction.DeleteServer -> {
                deleteServer(action.serverId)
            }
            else -> Unit
        }
    }
}
