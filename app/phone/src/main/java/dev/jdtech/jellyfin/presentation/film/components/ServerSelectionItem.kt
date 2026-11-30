package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyServer
import dev.jdtech.jellyfin.core.presentation.dummy.dummyServerAddress
import dev.jdtech.jellyfin.models.ServerWithAddresses
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.presentation.servers.LibraryScanStatus

@Composable
fun ServerSelectionItem(
    server: ServerWithAddresses,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onScan: () -> Unit = {},
    scanStatus: LibraryScanStatus? = null,
) {
    OutlinedCard(
        onClick = onClick,
        modifier = modifier,
        enabled = server.server.currentUserId != null,
        shape = MaterialTheme.shapes.large,
        border =
            BorderStroke(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
            ),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
    ) {
        Column(modifier = Modifier.padding(MaterialTheme.spacings.medium)) {
            Row(
                modifier = Modifier.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier.size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                else Color.Transparent,
                            ),
                ) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_server),
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.Center),
                        tint =
                            if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                            else LocalContentColor.current,
                    )
                }
                Spacer(modifier = Modifier.width(MaterialTheme.spacings.medium))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(text = server.server.name, style = MaterialTheme.typography.titleLarge)
                    server.mainAddress?.let { address ->
                        Spacer(modifier = Modifier.height(MaterialTheme.spacings.extraSmall))
                        Text(
                            text = address.address,
                            style = MaterialTheme.typography.bodyMedium,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 2,
                        )
                    }
                }
                if (!server.user?.accessToken.isNullOrBlank() && server.mainAddress != null) {
                    Spacer(modifier = Modifier.width(MaterialTheme.spacings.extraSmall))
                    TextButton(
                        onClick = onScan,
                        enabled = scanStatus != LibraryScanStatus.REQUESTING,
                        modifier = Modifier.widthIn(max = 140.dp),
                    ) {
                        Text(
                            stringResource(
                                if (scanStatus == LibraryScanStatus.REQUESTING)
                                    SetupR.string.library_scan_requesting
                                else SetupR.string.library_scan,
                            ),
                        )
                    }
                }
            }

            val statusMessage =
                when (scanStatus) {
                    LibraryScanStatus.REQUESTED -> SetupR.string.library_scan_requested
                    LibraryScanStatus.ADMIN_REQUIRED -> SetupR.string.library_scan_admin_required
                    LibraryScanStatus.FAILED -> SetupR.string.library_scan_failed
                    else -> null
                }
            if (statusMessage != null) {
                Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
                Text(
                    text = stringResource(statusMessage),
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (scanStatus == LibraryScanStatus.REQUESTED) LocalContentColor.current
                        else MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
@Preview
private fun ServerSelectionItemPreview() {
    FindroidTheme {
        ServerSelectionItem(
            server =
                ServerWithAddresses(
                    server = dummyServer,
                    addresses = listOf(dummyServerAddress),
                    user = null,
                ),
            selected = false,
            onClick = {},
        )
    }
}

@Composable
@Preview
private fun ServerSelectionItemSelectedPreview() {
    FindroidTheme {
        ServerSelectionItem(
            server =
                ServerWithAddresses(
                    server = dummyServer,
                    addresses = listOf(dummyServerAddress),
                    user = null,
                ),
            selected = true,
            onClick = {},
        )
    }
}
