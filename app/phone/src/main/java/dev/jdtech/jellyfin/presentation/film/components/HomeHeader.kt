package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode

@Composable
internal fun HomeHeader(
    serverName: String,
    onServerClick: () -> Unit,
    onSearchClick: () -> Unit,
    onUserClick: () -> Unit,
    onCustomize: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.studio_findroid),
                style = MaterialTheme.typography.headlineLarge,
            )
        }
        if (!LocalOfflineMode.current) {
            IconButton(onClick = onSearchClick, modifier = Modifier.size(48.dp)) {
                Icon(
                    painterResource(CoreR.drawable.ic_search),
                    stringResource(R.string.studio_search),
                )
            }
        }
        IconButton(onClick = onUserClick, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(CoreR.drawable.ic_user), stringResource(R.string.studio_settings))
        }
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onServerClick,
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            Row(
                modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(CoreR.drawable.ic_server),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    serverName.ifBlank { stringResource(R.string.studio_server) },
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    painterResource(CoreR.drawable.ic_chevron_down),
                    stringResource(R.string.studio_server),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        onCustomize?.let {
            IconButton(onClick = it, modifier = Modifier.size(48.dp)) {
                Icon(
                    painterResource(CoreR.drawable.ic_arrow_down_up),
                    stringResource(R.string.customize_home),
                )
            }
        }
    }
}
