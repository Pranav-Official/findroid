package dev.jdtech.jellyfin.film.presentation.media

import dev.jdtech.jellyfin.models.CuratedLibraryShelf
import dev.jdtech.jellyfin.models.FindroidCollection

data class MediaState(
    val libraries: List<FindroidCollection> = emptyList(),
    val curatedShelves: List<CuratedLibraryShelf> = emptyList(),
    val isLoading: Boolean = false,
    val error: Exception? = null,
)
