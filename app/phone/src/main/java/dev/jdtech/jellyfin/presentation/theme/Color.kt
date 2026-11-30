package dev.jdtech.jellyfin.presentation.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

internal val ProjectorInk = Color(0xFF151022)
internal val ProjectorLime = Color(0xFFD8F965)
internal val ProjectorIvory = Color(0xFFFFF8EA)
internal val ProjectorCoral = Color(0xFFFF9787)

internal val darkScheme =
    darkColorScheme(
        primary = ProjectorLime,
        onPrimary = ProjectorInk,
        primaryContainer = Color(0xFF353F18),
        onPrimaryContainer = Color(0xFFECFFA9),
        secondary = ProjectorCoral,
        onSecondary = Color(0xFF421A16),
        secondaryContainer = Color(0xFF512B34),
        onSecondaryContainer = Color(0xFFFFDAD0),
        tertiary = Color(0xFFD8B9FF),
        onTertiary = Color(0xFF311758),
        background = ProjectorInk,
        onBackground = ProjectorIvory,
        surface = ProjectorInk,
        onSurface = ProjectorIvory,
        onSurfaceVariant = Color(0xFFCEC3DB),
        outline = Color(0xFF998AA7),
        outlineVariant = Color(0xFF433750),
        surfaceContainerLowest = Color(0xFF110C1B),
        surfaceContainerLow = Color(0xFF1A1429),
        surfaceContainer = Color(0xFF211930),
        surfaceContainerHigh = Color(0xFF2B203A),
        surfaceContainerHighest = Color(0xFF352843),
        inverseSurface = Color(0xFFF3E8F7),
        inverseOnSurface = ProjectorInk,
    )

internal val lightScheme =
    lightColorScheme(
        primary = Color(0xFF3A4D00),
        onPrimary = Color.White,
        primaryContainer = ProjectorLime,
        onPrimaryContainer = ProjectorInk,
        secondary = Color(0xFF913B4C),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFD7D1),
        onSecondaryContainer = Color(0xFF511422),
        tertiary = Color(0xFF65448F),
        onTertiary = Color.White,
        background = ProjectorIvory,
        onBackground = ProjectorInk,
        surface = ProjectorIvory,
        onSurface = ProjectorInk,
        onSurfaceVariant = Color(0xFF5D4C63),
        outline = Color(0xFF806B85),
        outlineVariant = Color(0xFFD8CBD9),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFFFF3E0),
        surfaceContainer = Color(0xFFF8ECDF),
        surfaceContainerHigh = Color(0xFFF1E3DC),
        surfaceContainerHighest = Color(0xFFE9DADE),
        inverseSurface = ProjectorInk,
        inverseOnSurface = ProjectorIvory,
    )
