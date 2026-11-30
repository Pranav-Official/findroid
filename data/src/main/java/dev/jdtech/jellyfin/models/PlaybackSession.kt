package dev.jdtech.jellyfin.models

data class PlaybackSession(
    val id: String?,
    val mediaSourceId: String,
    val isTranscoded: Boolean,
)
