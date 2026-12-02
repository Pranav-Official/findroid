package dev.jdtech.jellyfin.presentation.connect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class ConnectViewModel
@Inject
constructor(
    val client: FindroidConnectClient,
) : ViewModel() {
    val sessions: StateFlow<List<RemoteSession>> = client.sessions
    val incoming = client.incoming

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun setMonitoring(active: Boolean) {
        if (active) client.startMonitoring() else client.stopMonitoring()
    }

    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                client.refreshSessions()
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun playstate(sessionId: String, command: String, seekMs: Long? = null) {
        viewModelScope.launch {
            client.sendPlaystate(sessionId, command, seekMs)
            delay(350)
            client.refreshSessions()
        }
    }

    fun command(sessionId: String, name: String, args: Map<String, String> = emptyMap()) {
        viewModelScope.launch {
            client.sendCommand(sessionId, name, args)
            delay(350)
            client.refreshSessions()
        }
    }

    fun instantCommand(sessionId: String, name: String, args: Map<String, String> = emptyMap()) {
        viewModelScope.launch {
            client.sendCommand(sessionId, name, args)
        }
    }

    fun handoff(sessionId: String, itemId: UUID, positionMs: Long, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = client.handoffPlayback(sessionId, itemId, positionMs)
            onDone(ok)
        }
    }
}
