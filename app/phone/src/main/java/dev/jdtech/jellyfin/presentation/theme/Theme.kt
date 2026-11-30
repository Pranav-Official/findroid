package dev.jdtech.jellyfin.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.jdtech.jellyfin.core.presentation.theme.Spacings

@Composable
fun FindroidTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (darkTheme) darkScheme else lightScheme
    MaterialTheme(colorScheme = scheme, shapes = shapes, typography = typography) {
        CompositionLocalProvider(
            LocalContentColor provides scheme.onBackground,
            LocalSpacings provides Spacings,
            content = content,
        )
    }
}
