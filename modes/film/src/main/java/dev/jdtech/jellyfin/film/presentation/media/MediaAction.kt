package dev.jdtech.jellyfin.film.presentation.media

import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.models.FindroidItem

sealed interface MediaAction {
    data class OnItemClick(val item: FindroidCollection) : MediaAction

    data class OnTitleClick(val item: FindroidItem) : MediaAction

    data object OnFavoritesClick : MediaAction

    data object OnRetryClick : MediaAction
}
