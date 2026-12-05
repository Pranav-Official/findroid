package dev.jdtech.jellyfin.presentation.settings

import android.view.View
import android.view.accessibility.CaptioningManager
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
import dev.jdtech.jellyfin.R
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.player.StyledSubtitleView
import dev.jdtech.jellyfin.settings.domain.models.SubtitleFont
import dev.jdtech.jellyfin.settings.domain.models.SubtitleStyle
import kotlin.math.roundToInt

private const val PREVIEW_MAGNIFICATION = 1.6f
private val cinema = SubtitleStyle()
private val defaultAppearance = cinema.copy(backgroundOpacity = 100, outline = false)
private val presets =
    listOf(
        R.string.subtitle_style_default to null,
        R.string.subtitle_style_cinema to cinema,
        R.string.subtitle_style_high_contrast to
            cinema.copy(size = 125, backgroundOpacity = 95, outline = false),
        R.string.subtitle_style_amber to
            cinema.copy(textColor = 0xFFFFCB66.toInt(), outlineWidth = 3),
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubtitleStyleScreen(
    navigateBack: () -> Unit,
    viewModel: SubtitleStyleViewModel = hiltViewModel(),
) {
    val savedStyle by viewModel.style.collectAsStateWithLifecycle()
    val style = savedStyle ?: defaultAppearance
    val update = viewModel::update
    val pinPreview = LocalConfiguration.current.screenHeightDp >= 600

    Scaffold(
        modifier = Modifier.fillMaxSize().recalculateWindowInsets(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.subtitle_style_title),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = navigateBack) {
                        Icon(
                            painterResource(CoreR.drawable.ic_arrow_left),
                            contentDescription = stringResource(R.string.subtitle_style_back),
                        )
                    }
                },
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                if (pinPreview) {
                    SubtitlePreview(
                        savedStyle,
                        Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
                Column(
                    modifier =
                        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (!pinPreview) SubtitlePreview(savedStyle)
                    StyleGroup(R.string.subtitle_style_presets) {
                        FlowRow(
                            modifier = Modifier.selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for ((label, preset) in presets) {
                                FilterChip(
                                    selected = savedStyle == preset,
                                    onClick = { update(preset) },
                                    label = { Text(stringResource(label)) },
                                )
                            }
                        }
                    }
                    StyleGroup(R.string.subtitle_style_text) {
                        Text(
                            stringResource(R.string.subtitle_style_font),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        FlowRow(
                            modifier = Modifier.selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (font in SubtitleFont.entries) {
                                val label =
                                    when (font) {
                                        SubtitleFont.SANS -> R.string.subtitle_style_sans
                                        SubtitleFont.SERIF -> R.string.subtitle_style_serif
                                        SubtitleFont.MONOSPACE -> R.string.subtitle_style_monospace
                                    }
                                FilterChip(
                                    selected = style.font == font,
                                    onClick = { update(style.copy(font = font)) },
                                    label = { Text(stringResource(label)) },
                                )
                            }
                        }
                        StyleSlider(
                            R.string.subtitle_style_size,
                            style.size,
                            SubtitleStyle.SIZE_RANGE,
                            percentage = true,
                        ) {
                            update(style.copy(size = it))
                        }
                        ColorControl(R.string.subtitle_style_text_color, style.textColor) {
                            update(style.copy(textColor = it))
                        }
                        StyleSlider(
                            R.string.subtitle_style_text_opacity,
                            style.textOpacity,
                            0..100,
                            percentage = true,
                        ) {
                            update(style.copy(textOpacity = it))
                        }
                    }
                    StyleGroup(R.string.subtitle_style_background) {
                        ColorControl(
                            R.string.subtitle_style_background_color,
                            style.backgroundColor,
                        ) {
                            update(style.copy(backgroundColor = it))
                        }
                        StyleSlider(
                            R.string.subtitle_style_background_opacity,
                            style.backgroundOpacity,
                            0..100,
                            percentage = true,
                        ) {
                            update(style.copy(backgroundOpacity = it))
                        }
                    }
                    StyleGroup(R.string.subtitle_style_outline) {
                        Row(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(
                                        value = style.outline,
                                        role = Role.Switch,
                                        onValueChange = { update(style.copy(outline = it)) },
                                    ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.subtitle_style_outline_enabled),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Switch(checked = style.outline, onCheckedChange = null)
                        }
                        StyleSlider(
                            R.string.subtitle_style_outline_width,
                            style.outlineWidth,
                            SubtitleStyle.OUTLINE_RANGE,
                            enabled = style.outline,
                        ) {
                            update(style.copy(outlineWidth = it))
                        }
                        ColorControl(
                            R.string.subtitle_style_outline_color,
                            style.outlineColor,
                            enabled = style.outline,
                        ) {
                            update(style.copy(outlineColor = it))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubtitlePreview(style: SubtitleStyle?, modifier: Modifier = Modifier) {
    val sample = stringResource(R.string.subtitle_style_sample)
    val cues = remember(sample) { listOf(Cue.Builder().setText(sample).build()) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.subtitle_style_preview),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(2f)
                .clip(MaterialTheme.shapes.large)
                .background(
                    Brush.horizontalGradient(
                        0f to MaterialTheme.colorScheme.surfaceContainerLowest,
                        0.43f to MaterialTheme.colorScheme.surfaceContainerHigh,
                        0.58f to MaterialTheme.colorScheme.secondaryContainer,
                        1f to MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                ),
        ) {
            if (style == null) {
                AndroidView(
                    factory = { context ->
                        SubtitleView(context).apply {
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            setUserDefaultStyle()
                            val captions = context.getSystemService(CaptioningManager::class.java)
                            val fontScale =
                                if (captions?.isEnabled == true) captions.fontScale else 1f
                            setFractionalTextSize(
                                SubtitleView.DEFAULT_TEXT_SIZE_FRACTION *
                                    fontScale *
                                    PREVIEW_MAGNIFICATION,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { it.setCues(cues) },
                )
            } else {
                AndroidView(
                    factory = { context ->
                        StyledSubtitleView(context).apply {
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    update = { it.setSubtitles(style, cues, PREVIEW_MAGNIFICATION) },
                )
            }
        }
    }
}

@Composable
private fun StyleGroup(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors =
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            content()
        }
    }
}

@Composable
private fun StyleSlider(
    @StringRes label: Int,
    value: Int,
    range: IntRange,
    percentage: Boolean = false,
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    val name = stringResource(label)
    val sliderState =
        rememberSliderState(
            value = value.toFloat(),
            steps = if (percentage) 0 else range.last - range.first - 1,
            trackRange = range.first.toFloat()..range.last.toFloat(),
        )
    sliderState.value = value.toFloat()
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(
                if (percentage) stringResource(R.string.subtitle_style_percent, value)
                else value.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            state = sliderState,
            onValueChange = { onChange(it.roundToInt()) },
            modifier = Modifier.semantics { contentDescription = name },
            enabled = enabled,
        )
    }
}

@Composable
private fun ColorControl(
    @StringRes label: Int,
    color: Int,
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val name = stringResource(label)
    val hex = "#%06X".format(color and 0xFFFFFF)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(label),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
        )
        OutlinedButton(
            onClick = { editing = true },
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = name },
        ) {
            Box(
                Modifier.size(18.dp)
                    .background(Color(color), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            )
            Text(hex, Modifier.padding(start = 8.dp))
        }
    }

    if (editing) {
        var value by rememberSaveable { mutableStateOf(hex) }
        val digits = value.trim().removePrefix("#")
        val colorValue = digits.takeIf { it.length == 6 }?.toIntOrNull(16)?.takeIf { it >= 0 }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (swatch in
                            listOf(
                                "#FFFFFF",
                                "#000000",
                                "#FFCB66",
                                "#FF9787",
                                "#D8F965",
                                "#A6E7FF",
                            )) {
                            FilterChip(
                                selected = value.equals(swatch, ignoreCase = true),
                                onClick = { value = swatch },
                                modifier = Modifier.semantics { contentDescription = swatch },
                                label = {
                                    Box(
                                        Modifier.size(24.dp)
                                            .background(
                                                Color(android.graphics.Color.parseColor(swatch)),
                                                CircleShape,
                                            )
                                            .border(
                                                1.dp,
                                                MaterialTheme.colorScheme.outline,
                                                CircleShape,
                                            ),
                                    )
                                },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text(stringResource(R.string.subtitle_style_hex)) },
                        supportingText =
                            if (colorValue == null) {
                                { Text(stringResource(R.string.subtitle_style_hex_error)) }
                            } else null,
                        isError = colorValue == null,
                        singleLine = true,
                        keyboardOptions =
                            KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = colorValue != null,
                    onClick = {
                        colorValue?.let { onChange(it or (0xFF shl 24)) }
                        editing = false
                    },
                ) {
                    Text(stringResource(R.string.subtitle_style_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { editing = false }) {
                    Text(stringResource(R.string.subtitle_style_cancel))
                }
            },
        )
    }
}
