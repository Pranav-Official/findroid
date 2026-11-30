package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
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
    OutlinedButton(
        onClick = { viewModel.toggleWatchLater(itemId) },
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(
            stringResource(
                if (itemId in state.watchLater) R.string.watch_later_remove
                else R.string.watch_later_add,
            ),
        )
    }
}
