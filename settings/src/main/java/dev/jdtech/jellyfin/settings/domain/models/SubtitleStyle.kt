package dev.jdtech.jellyfin.settings.domain.models

import android.graphics.Color
import kotlin.math.roundToInt
import org.json.JSONObject

enum class SubtitleFont(val family: String) {
    SANS("sans-serif"),
    SERIF("serif"),
    MONOSPACE("monospace"),
}

data class SubtitleStyle(
    val font: SubtitleFont = SubtitleFont.SANS,
    val size: Int = 100,
    val textColor: Int = Color.WHITE,
    val textOpacity: Int = 100,
    val backgroundColor: Int = Color.BLACK,
    val backgroundOpacity: Int = 0,
    val outline: Boolean = true,
    val outlineWidth: Int = 2,
    val outlineColor: Int = Color.BLACK,
) {
    val textArgb: Int
        get() = withOpacity(textColor, textOpacity)

    val backgroundArgb: Int
        get() = withOpacity(backgroundColor, backgroundOpacity)

    private fun withOpacity(color: Int, opacity: Int): Int =
        (color and 0xFFFFFF) or ((opacity * 255 / 100f).roundToInt() shl 24)

    fun encode(): String =
        JSONObject()
            .put("font", font.name)
            .put("size", size)
            .put("textColor", textColor)
            .put("textOpacity", textOpacity)
            .put("backgroundColor", backgroundColor)
            .put("backgroundOpacity", backgroundOpacity)
            .put("outline", outline)
            .put("outlineWidth", outlineWidth)
            .put("outlineColor", outlineColor)
            .toString()

    companion object {
        val SIZE_RANGE = 75..200
        val OUTLINE_RANGE = 1..6

        fun decode(value: String): SubtitleStyle? {
            if (value.isEmpty()) return null
            val values = runCatching { JSONObject(value) }.getOrNull() ?: return null
            val defaults = SubtitleStyle()
            return SubtitleStyle(
                font =
                    SubtitleFont.entries.firstOrNull { it.name == values.optString("font") }
                        ?: defaults.font,
                size = values.optInt("size", defaults.size).coerceIn(SIZE_RANGE),
                textColor = values.optInt("textColor", defaults.textColor),
                textOpacity = values.optInt("textOpacity", defaults.textOpacity).coerceIn(0, 100),
                backgroundColor = values.optInt("backgroundColor", defaults.backgroundColor),
                backgroundOpacity =
                    values.optInt("backgroundOpacity", defaults.backgroundOpacity).coerceIn(0, 100),
                outline = values.optBoolean("outline", defaults.outline),
                outlineWidth =
                    values.optInt("outlineWidth", defaults.outlineWidth).coerceIn(OUTLINE_RANGE),
                outlineColor = values.optInt("outlineColor", defaults.outlineColor),
            )
        }
    }
}
