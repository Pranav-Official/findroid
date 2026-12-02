package dev.jdtech.jellyfin.presentation.connect

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
    onInstantCommand: (sessionId: String, name: String, args: Map<String, String>) -> Unit,
    onPullHere: (session: RemoteSession) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedSessionId by remember(sessions) {
        mutableStateOf(sessions.firstOrNull()?.id)
    }
    val activeSession =
        sessions.firstOrNull { it.id == selectedSessionId } ?: sessions.firstOrNull()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .verticalScroll(rememberScrollState())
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
                            text = "Findroid Remote",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "Navigate, control & hand off playback",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                FilledTonalButton(onClick = onRefresh, enabled = !isRefreshing) {
                    Text(if (isRefreshing) "Checking…" else "Refresh")
                }
            }

            if (sessions.isEmpty() || activeSession == null) {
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
                                "Open Findroid on Linux or another device signed into the same Jellyfin account to use your phone as a remote or hand off playback.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                if (sessions.size > 1) {
                    Row(
                        modifier =
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sessions.forEach { s ->
                            val isSelected = s.id == activeSession.id
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color =
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border =
                                    if (isSelected) null
                                    else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.clickable { selectedSessionId = s.id },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (s.nowPlaying != null) {
                                        Box(
                                            modifier =
                                                Modifier.size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) {
                                                            MaterialTheme.colorScheme.onPrimary
                                                        } else {
                                                            MaterialTheme.colorScheme.primary
                                                        },
                                                    ),
                                        )
                                    }
                                    Text(
                                        text = s.deviceName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color =
                                            if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }

                RemoteSessionControlPad(
                    session = activeSession,
                    onPlaystate = onPlaystate,
                    onCommand = onCommand,
                    onInstantCommand = onInstantCommand,
                    onPullHere = { onPullHere(activeSession) },
                )
            }
        }
    }
}

@Composable
private fun RemoteSessionControlPad(
    session: RemoteSession,
    onPlaystate: (String, String, Long?) -> Unit,
    onCommand: (String, String, Map<String, String>) -> Unit,
    onInstantCommand: (String, String, Map<String, String>) -> Unit,
    onPullHere: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    var showKeyboard by remember(session.id) { mutableStateOf(false) }
    var searchDraft by remember(session.id) { mutableStateOf("") }
    val item = session.nowPlaying
    var sliderPos by remember(session.id, session.positionMs) {
        mutableFloatStateOf(session.positionMs.toFloat())
    }

    fun navTap(commandName: String) {
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onInstantCommand(session.id, commandName, emptyMap())
    }

    fun okTap() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onInstantCommand(session.id, "Select", emptyMap())
    }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Device status header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_tv),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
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
                        fontWeight = FontWeight.SemiBold,
                        color =
                            if (item != null && !session.isPaused) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            // Active playback banner + scrub + Pull here
            if (item != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            AsyncImage(
                                model = item.imageUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier =
                                    Modifier.width(76.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                item.episodeSubtitle?.let { sub ->
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Button(
                                onClick = onPullHere,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                colors =
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                            ) {
                                Text("Pull", style = MaterialTheme.typography.labelMedium)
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
                    }
                }
            }

            if (session.supportsRemote) {
                // Sculpted Circular TV D-Pad
                RemoteDPad(
                    onUp = { navTap("MoveUp") },
                    onDown = { navTap("MoveDown") },
                    onLeft = { navTap("MoveLeft") },
                    onRight = { navTap("MoveRight") },
                    onOk = { okTap() },
                )

                // Navigation row: Back · Home · Search · Fullscreen
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RemotePillAction(
                        icon = CoreR.drawable.ic_arrow_left,
                        label = "Back",
                        onClick = { navTap("Back") },
                        modifier = Modifier.weight(1f),
                    )
                    RemotePillAction(
                        icon = CoreR.drawable.ic_home,
                        label = "Home",
                        onClick = { navTap("GoHome") },
                        modifier = Modifier.weight(1f),
                    )
                    RemotePillAction(
                        icon = CoreR.drawable.ic_search,
                        label = "Search",
                        highlighted = showKeyboard,
                        onClick = {
                            navTap("GoToSearch")
                            showKeyboard = !showKeyboard
                        },
                        modifier = Modifier.weight(1f),
                    )
                    RemotePillAction(
                        icon = R.drawable.ic_fullscreen,
                        label = "Full",
                        onClick = { navTap("ToggleFullscreen") },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Media transport & volume rocker
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Transport cluster
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (item != null) {
                                    onPlaystate(
                                        session.id,
                                        "Seek",
                                        (session.positionMs - 10_000L).coerceAtLeast(0L),
                                    )
                                } else {
                                    onInstantCommand(session.id, "PageUp", emptyMap())
                                }
                            },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                painterResource(CoreR.drawable.ic_rewind),
                                contentDescription = "Rewind 10s",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        FilledIconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onPlaystate(session.id, "PlayPause", null)
                            },
                            modifier = Modifier.size(50.dp),
                            colors =
                                IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                        ) {
                            Icon(
                                painter =
                                    painterResource(
                                        if (item != null && !session.isPaused) CoreR.drawable.ic_pause
                                        else CoreR.drawable.ic_play,
                                    ),
                                contentDescription = "Play or Pause",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (item != null) {
                                    val target = session.positionMs + 30_000L
                                    val clamped =
                                        if (item.runtimeMs > 0L) target.coerceAtMost(item.runtimeMs)
                                        else target
                                    onPlaystate(session.id, "Seek", clamped)
                                } else {
                                    onInstantCommand(session.id, "PageDown", emptyMap())
                                }
                            },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                painterResource(CoreR.drawable.ic_fast_forward),
                                contentDescription = "Forward 30s",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (item != null) {
                            FilledTonalIconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onPlaystate(session.id, "Stop", null)
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    painterResource(CoreR.drawable.ic_x),
                                    contentDescription = "Stop playback",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    // Volume rocker pill
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onInstantCommand(session.id, "VolumeDown", emptyMap())
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    painterResource(CoreR.drawable.ic_minus_fat),
                                    contentDescription = "Volume down",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onCommand(session.id, "ToggleMute", emptyMap())
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    painterResource(
                                        if (session.isMuted) CoreR.drawable.ic_volume_0
                                        else CoreR.drawable.ic_volume,
                                    ),
                                    contentDescription = if (session.isMuted) "Unmute" else "Mute",
                                    tint =
                                        if (session.isMuted) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onInstantCommand(session.id, "VolumeUp", emptyMap())
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    painterResource(CoreR.drawable.ic_plus),
                                    contentDescription = "Volume up",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                // Collapsible keyboard bar (never steals focus on open)
                AnimatedVisibility(visible = showKeyboard) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = searchDraft,
                            onValueChange = { searchDraft = it },
                            placeholder = { Text("Search on ${session.deviceName}…") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions =
                                KeyboardActions(
                                    onSend = {
                                        val text = searchDraft.trim()
                                        if (text.isNotEmpty()) {
                                            onInstantCommand(
                                                session.id,
                                                "SendString",
                                                mapOf("String" to text),
                                            )
                                            searchDraft = ""
                                        }
                                    },
                                ),
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            enabled = searchDraft.isNotBlank(),
                            onClick = {
                                val text = searchDraft.trim()
                                if (text.isNotEmpty()) {
                                    onInstantCommand(
                                        session.id,
                                        "SendString",
                                        mapOf("String" to text),
                                    )
                                    searchDraft = ""
                                }
                            },
                        ) {
                            Text("Send")
                        }
                    }
                }
            } else if (item != null) {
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
        }
    }
}

@Composable
private fun RemoteDPad(
    onUp: () -> Unit,
    onDown: () -> Unit,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    onOk: () -> Unit,
) {
    Surface(
        modifier = Modifier.size(216.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Up
            Box(
                modifier =
                    Modifier.align(Alignment.TopCenter)
                        .padding(top = 6.dp)
                        .size(width = 88.dp, height = 60.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = onUp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_chevron_up),
                    contentDescription = "Up",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(26.dp),
                )
            }

            // Down
            Box(
                modifier =
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = 6.dp)
                        .size(width = 88.dp, height = 60.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = onDown),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_chevron_down),
                    contentDescription = "Down",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(26.dp),
                )
            }

            // Left (chevron_down rotated 90 deg)
            Box(
                modifier =
                    Modifier.align(Alignment.CenterStart)
                        .padding(start = 6.dp)
                        .size(width = 60.dp, height = 88.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = onLeft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_chevron_down),
                    contentDescription = "Left",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(26.dp).rotate(90f),
                )
            }

            // Right (chevron_down rotated -90 deg)
            Box(
                modifier =
                    Modifier.align(Alignment.CenterEnd)
                        .padding(end = 6.dp)
                        .size(width = 60.dp, height = 88.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(onClick = onRight),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_chevron_down),
                    contentDescription = "Right",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(26.dp).rotate(-90f),
                )
            }

            // Center OK button
            Surface(
                modifier = Modifier.align(Alignment.Center).size(76.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                shadowElevation = 6.dp,
                onClick = onOk,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "OK",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun RemotePillAction(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    Surface(
        modifier = modifier.height(50.dp),
        shape = RoundedCornerShape(14.dp),
        color =
            if (highlighted) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
        border =
            BorderStroke(
                1.dp,
                if (highlighted) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
            ),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                tint =
                    if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color =
                    if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
