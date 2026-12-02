package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.connect.ConnectHeaderButton
import dev.jdtech.jellyfin.presentation.utils.LocalOfflineMode

@Composable
internal fun HomeHeader(
    serverName: String,
    onServerClick: () -> Unit,
    onSearchClick: () -> Unit,
    onUserClick: () -> Unit,
    onCustomize: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onConnectClick: (() -> Unit)? = null,
    hasConnectDevices: Boolean = false,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier =
                Modifier.weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onServerClick)
                    .padding(vertical = 2.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                stringResource(R.string.studio_findroid),
                style = MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(CoreR.drawable.ic_server),
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    serverName.ifBlank { stringResource(R.string.studio_server) },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    painterResource(CoreR.drawable.ic_chevron_down),
                    stringResource(R.string.studio_server),
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!LocalOfflineMode.current) {
            onConnectClick?.let { connectClick ->
                ConnectHeaderButton(
                    hasDevices = hasConnectDevices,
                    onClick = connectClick,
                )
            }
            IconButton(onClick = onSearchClick, modifier = Modifier.size(48.dp)) {
                Icon(
                    painterResource(CoreR.drawable.ic_search),
                    stringResource(R.string.studio_search),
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
        IconButton(onClick = onUserClick, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(CoreR.drawable.ic_settings), stringResource(R.string.studio_settings))
        }
    }
}
