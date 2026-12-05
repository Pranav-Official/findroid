package dev.jdtech.jellyfin.models

import androidx.compose.runtime.Immutable

@Immutable
data class PlaybackSession(
    val id: String?,
    val mediaSourceId: String,
    val isTranscoded: Boolean,
)
