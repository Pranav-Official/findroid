package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.film.presentation.home.PersonalHomeViewModel
import java.util.UUID

@Composable
internal fun WatchLaterButton(
    itemId: UUID,
    viewModel: PersonalHomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.profile == null) return
    val saved = itemId in state.watchLater
    FilledTonalIconButton(
        onClick = { viewModel.toggleWatchLater(itemId) },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.size(52.dp),
        colors =
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor =
                    if (saved) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainer,
                contentColor =
                    if (saved) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Icon(
            painter =
                painterResource(
                    if (saved) R.drawable.ic_bookmark_filled else R.drawable.ic_bookmark,
                ),
            contentDescription =
                stringResource(
                    if (saved) R.string.watch_later_remove else R.string.watch_later_add,
                ),
        )
    }
}
