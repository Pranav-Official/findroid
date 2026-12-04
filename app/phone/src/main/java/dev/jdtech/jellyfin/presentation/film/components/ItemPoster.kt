package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.jdtech.jellyfin.models.FindroidBoxSet
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem

enum class Direction {
    HORIZONTAL,
    VERTICAL,
}

@Composable
fun ItemPoster(item: FindroidItem, direction: Direction, modifier: Modifier = Modifier) {
    val source =
        if (direction == Direction.HORIZONTAL) {
            if (item is FindroidEpisode) item.images.primary ?: item.images.showBackdrop
            else item.images.backdrop ?: item.images.primary
        } else {
            if (item is FindroidEpisode) item.images.showPrimary ?: item.images.primary
            else item.images.primary ?: item.images.backdrop
        }
    val artworkSize = modifier.aspectRatio(if (direction == Direction.HORIZONTAL) 1.77f else 0.66f)
    val posters = (item as? FindroidBoxSet)?.carouselPosters.orEmpty()
    if (posters.isEmpty()) StudioArtwork(source, artworkSize)
    else RotatingArtwork(posters, artworkSize)
}
