package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable

@Immutable
data class DiscoveredServer(val id: String, val name: String, val address: String)
