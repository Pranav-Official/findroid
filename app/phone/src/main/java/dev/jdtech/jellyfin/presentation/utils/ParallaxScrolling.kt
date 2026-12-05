package dev.jdtech.jellyfin.presentation.utils

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset

fun Modifier.parallaxLayoutModifier(scrollState: ScrollState, rate: Int) =
    offset { IntOffset(0, if (rate > 0) scrollState.value / rate else scrollState.value) }

fun Modifier.parallaxLayoutModifier(lazyListState: LazyListState, rate: Int) =
    offset {
        IntOffset(
            0,
            if (rate > 0) lazyListState.firstVisibleItemScrollOffset / rate
            else lazyListState.firstVisibleItemScrollOffset,
        )
    }
