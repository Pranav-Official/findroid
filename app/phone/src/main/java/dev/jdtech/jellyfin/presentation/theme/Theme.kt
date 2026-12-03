package dev.jdtech.jellyfin.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.jdtech.jellyfin.core.presentation.theme.Spacings

@Composable
fun FindroidTheme(
    colorThemeId: String = AppColorTheme.FINDROID.id,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = AppColorTheme.fromId(colorThemeId)
    val scheme = if (darkTheme) palette.darkColors else palette.lightColors
    MaterialTheme(colorScheme = scheme, shapes = shapes, typography = typography) {
        CompositionLocalProvider(
            LocalContentColor provides scheme.onBackground,
            LocalSpacings provides Spacings,
            content = content,
        )
    }
}
