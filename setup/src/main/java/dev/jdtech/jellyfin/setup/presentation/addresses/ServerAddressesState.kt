package dev.jdtech.jellyfin.setup.presentation.addresses

data class ServerAddressesState(
    val mainAddress: String = "",
    val localAddress: String = "",
    val wifiSsid: String = "",
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val error: ServerAddressError? = null,
)

enum class ServerAddressError {
    INVALID_MAIN,
    INVALID_LOCAL,
    INCOMPLETE_LOCAL,
    MAIN_SERVER_MISMATCH,
    LOCAL_SERVER_MISMATCH,
    MAIN_UNREACHABLE,
    LOCAL_UNREACHABLE,
    SAVE_FAILED,
}
