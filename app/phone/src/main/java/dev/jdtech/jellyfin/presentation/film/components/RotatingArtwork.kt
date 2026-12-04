package dev.jdtech.jellyfin.presentation.film.components

import android.net.Uri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay

@Composable
internal fun RotatingArtwork(images: List<Uri>, modifier: Modifier = Modifier) {
    var index by remember(images) { mutableIntStateOf(0) }
    LaunchedEffect(images) {
        if (images.size <= 1) return@LaunchedEffect
        while (true) {
            delay(6500L)
            index = (index + 1) % images.size
        }
    }
    Crossfade(
        targetState = images.getOrNull(index),
        modifier = modifier,
        animationSpec = tween(550),
        label = "Collection artwork",
    ) { image ->
        StudioArtwork(image, Modifier.fillMaxSize())
    }
}
