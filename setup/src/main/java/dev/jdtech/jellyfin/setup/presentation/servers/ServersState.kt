package dev.jdtech.jellyfin.setup.presentation.servers

import dev.jdtech.jellyfin.models.ServerWithAddresses

data class ServersState(
    val servers: List<ServerWithAddresses> = emptyList(),
    val libraryScans: Map<String, LibraryScanStatus> = emptyMap(),
)

enum class LibraryScanStatus {
    REQUESTING,
    REQUESTED,
    ADMIN_REQUIRED,
    FAILED,
}
