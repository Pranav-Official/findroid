package dev.jdtech.jellyfin.presentation.connect

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR

private fun formatClock(ms: Long): String {
    val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
fun ConnectHeaderButton(
    hasDevices: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.size(48.dp), contentAlignment = Alignment.Center) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_cast_connect),
                contentDescription = "Findroid Connect",
                tint =
                    if (hasDevices) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface,
            )
        }
        if (hasDevices) {
            Box(
                modifier =
                    Modifier.align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 10.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
fun ConnectMiniBar(
    session: RemoteSession,
    onOpen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = session.nowPlaying ?: return
    val progress =
        if (item.runtimeMs > 0L) {
            (session.positionMs.toFloat() / item.runtimeMs.toFloat()).coerceIn(0f, 1f)
        } else 0f

    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 4.dp,
    ) {
        Column(modifier = Modifier.clickable(onClick = onOpen)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AsyncImage(
                    model = item.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier.width(56.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text =
                            if (session.isPaused) "Paused on ${session.deviceName}"
                            else "Playing on ${session.deviceName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (session.supportsRemote) {
                    FilledIconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier.size(40.dp),
                        colors =
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                    ) {
                        Icon(
                            painter =
                                painterResource(
                                    if (session.isPaused) CoreR.drawable.ic_play
                                    else CoreR.drawable.ic_pause,
                                ),
                            contentDescription = if (session.isPaused) "Resume" else "Pause",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (progress > 0f) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(2.5.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindroidConnectSheet(
    sessions: List<RemoteSession>,
    isRefreshing: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onPlaystate: (sessionId: String, command: String, seekMs: Long?) -> Unit,
    onCommand: (sessionId: String, name: String, args: Map<String, String>) -> Unit,
    onPullHere: (session: RemoteSession) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_cast_connect),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = "Findroid Connect",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "Control Linux or hand off playback",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                FilledTonalButton(onClick = onRefresh, enabled = !isRefreshing) {
                    Text(if (isRefreshing) "Checking…" else "Refresh")
                }
            }

            if (sessions.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "No other Findroid devices online",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text =
                                "Open Findroid on Linux or another device signed into the same Jellyfin account to control playback or hand off seamlessly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(sessions, key = { it.id }) { session ->
                        RemoteSessionCard(
                            session = session,
                            onPlaystate = onPlaystate,
                            onCommand = onCommand,
                            onPullHere = { onPullHere(session) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteSessionCard(
    session: RemoteSession,
    onPlaystate: (String, String, Long?) -> Unit,
    onCommand: (String, String, Map<String, String>) -> Unit,
    onPullHere: () -> Unit,
) {
    var searchDraft by remember(session.id) { mutableStateOf("") }
    val item = session.nowPlaying
    var sliderPos by remember(session.id, session.positionMs) {
        mutableFloatStateOf(session.positionMs.toFloat())
    }
    var volumePos by remember(session.id, session.volumeLevel) {
        mutableFloatStateOf((session.volumeLevel ?: 100).toFloat())
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = session.deviceName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = session.client,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color =
                        if (item != null && !session.isPaused) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                ) {
                    Text(
                        text =
                            when {
                                item != null && !session.isPaused -> "Playing"
                                item != null -> "Paused"
                                else -> "Ready"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (item != null && !session.isPaused) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            if (item != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(
                        model = item.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier =
                            Modifier.width(96.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        item.episodeSubtitle?.let { sub ->
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (item.runtimeMs > 0L && session.supportsRemote) {
                    Column {
                        Slider(
                            value = sliderPos.coerceIn(0f, item.runtimeMs.toFloat()),
                            onValueChange = { sliderPos = it },
                            onValueChangeFinished = {
                                onPlaystate(session.id, "Seek", sliderPos.toLong())
                            },
                            valueRange = 0f..item.runtimeMs.toFloat(),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = formatClock(sliderPos.toLong()),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatClock(item.runtimeMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (session.supportsRemote) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                onPlaystate(
                                    session.id,
                                    "Seek",
                                    (session.positionMs - 10_000L).coerceAtLeast(0L),
                                )
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(painterResource(CoreR.drawable.ic_rewind), "Rewind 10s")
                        }
                        FilledIconButton(
                            onClick = { onPlaystate(session.id, "PlayPause", null) },
                            modifier = Modifier.size(54.dp),
                            colors =
                                IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                        ) {
                            Icon(
                                painter =
                                    painterResource(
                                        if (session.isPaused) CoreR.drawable.ic_play
                                        else CoreR.drawable.ic_pause,
                                    ),
                                contentDescription = if (session.isPaused) "Resume" else "Pause",
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                val target = session.positionMs + 30_000L
                                val clamped =
                                    if (item.runtimeMs > 0L) target.coerceAtMost(item.runtimeMs)
                                    else target
                                onPlaystate(session.id, "Seek", clamped)
                            },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(painterResource(CoreR.drawable.ic_fast_forward), "Forward 30s")
                        }
                        FilledTonalIconButton(
                            onClick = { onPlaystate(session.id, "Stop", null) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(painterResource(CoreR.drawable.ic_x), "Stop")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = { onCommand(session.id, "ToggleMute", emptyMap()) },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                painterResource(
                                    if (session.isMuted) CoreR.drawable.ic_volume_0
                                    else CoreR.drawable.ic_volume,
                                ),
                                contentDescription = if (session.isMuted) "Unmute" else "Mute",
                            )
                        }
                        Slider(
                            value = if (session.isMuted) 0f else volumePos,
                            onValueChange = { volumePos = it },
                            onValueChangeFinished = {
                                onCommand(
                                    session.id,
                                    "SetVolume",
                                    mapOf("Volume" to volumePos.toInt().toString()),
                                )
                            },
                            valueRange = 0f..100f,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Button(
                    onClick = onPullHere,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                ) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_play),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Continue on this phone")
                }
            }

            if (session.supportsRemote) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = searchDraft,
                        onValueChange = { searchDraft = it },
                        placeholder = { Text("Type to search on ${session.deviceName}…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        enabled = searchDraft.isNotBlank(),
                        onClick = {
                            val text = searchDraft.trim()
                            if (text.isNotEmpty()) {
                                onCommand(session.id, "SendString", mapOf("String" to text))
                                searchDraft = ""
                            }
                        },
                    ) {
                        Text("Send")
                    }
                }
            }
        }
    }
}
