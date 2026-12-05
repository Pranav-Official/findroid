package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable

@Immutable
data class PlaybackConnection(
    val address: String,
    val maxBitrate: Int?,
    val available: Boolean,
)
