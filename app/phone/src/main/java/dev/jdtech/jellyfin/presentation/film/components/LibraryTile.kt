package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.models.FindroidCollection
import dev.jdtech.jellyfin.presentation.theme.ProjectorCoral
import dev.jdtech.jellyfin.presentation.theme.ProjectorInk
import dev.jdtech.jellyfin.presentation.theme.ProjectorIvory

@Composable
internal fun LibraryTile(
    library: FindroidCollection,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val image = library.images.backdrop ?: library.images.primary
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 132.dp)
                .clip(MaterialTheme.shapes.large)
                .background(ProjectorInk)
                .clickable(onClick = onClick),
    ) {
        if (image != null) {
            StudioArtwork(image, Modifier.matchParentSize())
        }
        Box(
            Modifier.matchParentSize()
                .background(
                    Brush.verticalGradient(listOf(ProjectorInk.copy(alpha = .15f), ProjectorInk)),
                ),
        )
        if (image == null) {
            Icon(
                painterResource(CoreR.drawable.ic_library),
                contentDescription = null,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
                tint = ProjectorCoral,
            )
        }
        Row(
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                library.name,
                style = MaterialTheme.typography.titleLarge,
                color = ProjectorIvory,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painterResource(CoreR.drawable.ic_arrow_right),
                contentDescription = null,
                tint = ProjectorCoral,
            )
        }
    }
}
