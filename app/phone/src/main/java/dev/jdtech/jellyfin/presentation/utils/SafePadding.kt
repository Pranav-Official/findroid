package dev.jdtech.jellyfin.presentation.utils

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass

data class SafePadding(val start: Dp, val top: Dp, val end: Dp, val bottom: Dp)

@Composable
fun rememberSafePadding(handleStartInsets: Boolean = true): SafePadding {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    val windowSizeClass = currentWindowAdaptiveInfo().windowSizeClass

    // `WindowInsets.safeDrawing` is a @Composable read, so the raw inset values have to be
    // resolved here; only the Dp conversion and the breakpoint decision are remembered.
    val safeDrawing = WindowInsets.safeDrawing
    val insetStart = safeDrawing.getLeft(density, layoutDirection)
    val insetTop = safeDrawing.getTop(density)
    val insetEnd = safeDrawing.getRight(density, layoutDirection)
    val insetBottom = safeDrawing.getBottom(density)

    return remember(insetStart, insetTop, insetEnd, insetBottom, windowSizeClass, handleStartInsets) {
        val safePaddingStart =
            if (handleStartInsets) {
                with(density) { insetStart.toDp() }
            } else {
                // Navigation rail handles safe drawing inset in medium and expanded width
                when {
                    windowSizeClass.isWidthAtLeastBreakpoint(
                        WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND,
                    ) -> 0.dp
                    windowSizeClass.isWidthAtLeastBreakpoint(
                        WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND,
                    ) -> 0.dp
                    else -> with(density) { insetStart.toDp() }
                }
            }

        SafePadding(
            start = safePaddingStart,
            top = with(density) { insetTop.toDp() },
            end = with(density) { insetEnd.toDp() },
            bottom = with(density) { insetBottom.toDp() },
        )
    }
}
