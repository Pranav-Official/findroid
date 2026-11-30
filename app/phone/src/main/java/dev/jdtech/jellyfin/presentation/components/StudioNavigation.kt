package dev.jdtech.jellyfin.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import dev.jdtech.jellyfin.TabBarItem
import dev.jdtech.jellyfin.presentation.theme.ProjectorInk
import dev.jdtech.jellyfin.presentation.theme.ProjectorIvory
import dev.jdtech.jellyfin.presentation.theme.ProjectorLime

@Composable
internal fun StudioNavigation(
    items: List<TabBarItem>,
    selected: NavKey,
    rail: Boolean,
    onSelect: (TabBarItem) -> Unit,
) {
    if (rail) {
        Column(
            modifier =
                Modifier.fillMaxHeight()
                    .background(ProjectorInk)
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                    .padding(8.dp)
                    .selectableGroup(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { item ->
                StudioDestination(item, item.route == selected, { onSelect(item) })
            }
        }
    } else {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .background(ProjectorInk)
                    .windowInsetsPadding(
                        WindowInsets.navigationBars
                            .union(WindowInsets.displayCutout)
                            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items.forEach { item ->
                StudioDestination(
                    item,
                    item.route == selected,
                    { onSelect(item) },
                    Modifier.weight(1f),
                    compact = items.size > 3,
                )
            }
        }
    }
}

@Composable
private fun StudioDestination(
    item: TabBarItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val shape = MaterialTheme.shapes.medium
    Box(
        modifier =
            modifier
                .heightIn(min = 54.dp)
                .clip(shape)
                .then(if (selected) Modifier.background(ProjectorLime) else Modifier)
                .selectable(
                    selected = selected,
                    enabled = item.enabled,
                    role = Role.Tab,
                    onClick = onClick,
                )
                .padding(horizontal = if (compact) 3.dp else 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val color =
            if (selected) ProjectorInk
            else ProjectorIvory.copy(alpha = if (item.enabled) 0.88f else 0.55f)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(painterResource(item.icon), contentDescription = null, tint = color)
            Text(
                stringResource(item.title),
                style =
                    if (compact) MaterialTheme.typography.labelSmall
                    else MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = if (compact) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
                color = color,
            )
        }
    }
}
