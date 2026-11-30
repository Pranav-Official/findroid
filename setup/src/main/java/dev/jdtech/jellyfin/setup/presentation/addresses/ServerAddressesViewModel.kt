package dev.jdtech.jellyfin.setup.presentation.addresses

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import java.net.URI
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ServerAddressesViewModel
@Inject
constructor(
    private val application: Application,
    private val database: ServerDatabaseDao,
    private val jellyfinApi: JellyfinApi,
) : ViewModel() {
    private val _state = MutableStateFlow(ServerAddressesState())
    val state = _state.asStateFlow()
    private val savedChannel = Channel<Unit>(Channel.BUFFERED)
    val saved = savedChannel.receiveAsFlow()

    fun loadAddresses(serverId: String) {
        viewModelScope.launch {
            val saved = database.getServerWithAddressAndUser(serverId) ?: return@launch
            _state.value =
                ServerAddressesState(
                    mainAddress = saved.address?.address.orEmpty(),
                    localAddress = saved.server.localAddress.orEmpty(),
                    wifiSsid = saved.server.localWifiSsid.orEmpty(),
                    loaded = true,
                )
        }
    }

    fun setMainAddress(value: String) {
        _state.update { it.copy(mainAddress = value, error = null) }
    }

    fun setLocalAddress(value: String) {
        _state.update { it.copy(localAddress = value, error = null) }
    }

    fun setWifiSsid(value: String) {
        _state.update { it.copy(wifiSsid = value, error = null) }
    }

    fun saveAddresses(serverId: String) {
        val draft = _state.value
        if (!draft.loaded || draft.saving) return
        _state.update { it.copy(saving = true, error = null) }

        viewModelScope.launch {
            try {
                val error = save(serverId, draft)
                if (error == null) savedChannel.send(Unit)
                _state.update { it.copy(error = error) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(error = ServerAddressError.SAVE_FAILED) }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }

    private suspend fun save(serverId: String, draft: ServerAddressesState): ServerAddressError? {
        val main = draft.mainAddress.trim()
        val local = draft.localAddress.trim().ifEmpty { null }
        val ssid = draft.wifiSsid.ifEmpty { null }
        val saved =
            database.getServerWithAddressAndUser(serverId) ?: return ServerAddressError.SAVE_FAILED

        if (!isHttpAddress(main)) return ServerAddressError.INVALID_MAIN
        if ((local == null) != (ssid == null)) return ServerAddressError.INCOMPLETE_LOCAL
        if (local != null && (!isHttpAddress(local) || local.trimEnd('/') == main.trimEnd('/'))) {
            return ServerAddressError.INVALID_LOCAL
        }

        if (main != saved.address?.address) {
            verifyAddress(main, serverId, isLocal = false)?.let {
                return it
            }
        }
        if (local != null && local != saved.server.localAddress) {
            verifyAddress(local, serverId, isLocal = true)?.let {
                return it
            }
        }

        database.saveServerAddresses(serverId, main, local, ssid)
        jellyfinApi.updateServerAddresses(
            saved.server.copy(localAddress = local, localWifiSsid = ssid),
            main,
        )
        return null
    }

    private fun isHttpAddress(address: String): Boolean {
        val url = runCatching { URI(address) }.getOrNull() ?: return false
        return url.scheme?.lowercase() in setOf("http", "https") &&
            url.host != null &&
            url.rawUserInfo == null &&
            url.rawQuery == null &&
            url.rawFragment == null &&
            (url.port == -1 || url.port in 1..65535)
    }

    private suspend fun verifyAddress(
        address: String,
        serverId: String,
        isLocal: Boolean,
    ): ServerAddressError? {
        val verifier = JellyfinApi(application, requestTimeout = 5_000)
        verifier.useLoginAddress(address)
        val info =
            try {
                verifier.systemApi.getPublicSystemInfo().content
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return if (isLocal) ServerAddressError.LOCAL_UNREACHABLE
                else ServerAddressError.MAIN_UNREACHABLE
            }
        if (info.id == serverId) return null
        return if (isLocal) ServerAddressError.LOCAL_SERVER_MISMATCH
        else ServerAddressError.MAIN_SERVER_MISMATCH
    }
}
