package dev.jdtech.jellyfin.presentation.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.jdtech.jellyfin.R

private val display = FontFamily(Font(R.font.bricolage_grotesque_bold, FontWeight.Bold))
private val defaults = Typography()

internal val synopsisTextStyle = defaults.bodyMedium.copy(fontSize = 13.sp, lineHeight = 19.sp)

internal val typography =
    defaults.copy(
        displayLarge =
            defaults.displayLarge.copy(
                fontFamily = display,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.9).sp,
            ),
        displayMedium =
            defaults.displayMedium.copy(
                fontFamily = display,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.75).sp,
            ),
        displaySmall =
            defaults.displaySmall.copy(
                fontFamily = display,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
            ),
        headlineLarge =
            defaults.headlineLarge.copy(
                fontFamily = display,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
            ),
        headlineMedium =
            defaults.headlineMedium.copy(
                fontFamily = display,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
            ),
        headlineSmall =
            defaults.headlineSmall.copy(
                fontFamily = display,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.25).sp,
            ),
        titleLarge = defaults.titleLarge.copy(fontFamily = display, fontWeight = FontWeight.Bold),
    )
