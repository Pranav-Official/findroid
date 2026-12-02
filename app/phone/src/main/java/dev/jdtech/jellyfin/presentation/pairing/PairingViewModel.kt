package dev.jdtech.jellyfin.presentation.pairing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PairingUiState(
    val candidate: PairingPayload? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val result: PairingResult? = null,
)

@HiltViewModel
internal class PairingViewModel
@Inject
constructor(
    private val manager: PairingManager,
) : ViewModel() {
    private val _state = MutableStateFlow(PairingUiState())
    val state: StateFlow<PairingUiState> = _state.asStateFlow()

    fun onCodeDetected(raw: String) {
        if (_state.value.candidate != null || _state.value.busy) return
        val parsed = PairingParser.parse(raw)
        parsed
            .onSuccess { payload ->
                _state.update { it.copy(candidate = payload, error = null) }
            }
            .onFailure { err ->
                _state.update { it.copy(error = err.message ?: "Invalid Findroid pairing code.") }
            }
    }

    fun clearCandidate() {
        _state.update { PairingUiState() }
    }

    fun confirmPair(onComplete: (PairingResult) -> Unit) {
        val payload = _state.value.candidate ?: return
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            runCatching { manager.apply(payload) }
                .onSuccess { result ->
                    _state.update { it.copy(busy = false, result = result) }
                    onComplete(result)
                }
                .onFailure { err ->
                    _state.update {
                        it.copy(
                            busy = false,
                            error = err.message ?: "Could not complete pairing.",
                        )
                    }
                }
        }
    }
}
