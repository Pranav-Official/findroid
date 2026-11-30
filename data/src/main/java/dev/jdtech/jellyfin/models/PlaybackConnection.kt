package dev.jdtech.jellyfin.models

data class PlaybackConnection(
    val address: String,
    val maxBitrate: Int?,
    val available: Boolean,
)
