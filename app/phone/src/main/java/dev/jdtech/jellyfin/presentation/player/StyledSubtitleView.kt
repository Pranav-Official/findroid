package dev.jdtech.jellyfin.presentation.player

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.AttributeSet
import android.view.View
import androidx.media3.common.text.Cue
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import dev.jdtech.jellyfin.settings.domain.models.SubtitleStyle
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Draws user-styled text cues with a variable-width outline. Vertical, sheared, and bitmap cues
 * stay on Media3's renderer.
 */
class StyledSubtitleView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var style = SubtitleStyle()
    private var magnification = 1f
    private var cues: List<Cue> = emptyList()
    private var layouts: List<PlacedCue> = emptyList()

    private data class PlacedCue(val layout: StaticLayout, val left: Float, val top: Float)

    fun setSubtitles(style: SubtitleStyle, cues: List<Cue>, magnification: Float = 1f) {
        if (this.style == style && this.cues == cues && this.magnification == magnification) return
        this.style = style
        this.magnification = magnification
        this.cues = cues
        updateLayouts()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateLayouts()
    }

    private fun updateLayouts() {
        val maxWidth = (width * 0.9f).roundToInt()
        paint.typeface = Typeface.create(style.font.family, Typeface.NORMAL)
        paint.textSize = height * TEXT_SIZE_FRACTION * style.size / 100 * magnification
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = style.outlineWidth * height / 360f * magnification
        backgroundPaint.color = style.backgroundArgb
        if (maxWidth < 1 || height < 1) {
            layouts = emptyList()
            invalidate()
            return
        }

        var defaultBottom = height * (1 - SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION)
        layouts =
            cues
                .asReversed()
                .mapNotNull { cue ->
                    val text = cue.text?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val styledText = text.keepEmphasis()
                    val layoutWidth =
                        if (cue.size == Cue.DIMEN_UNSET) {
                            ceil(Layout.getDesiredWidth(styledText, paint))
                                .toInt()
                                .coerceIn(1, maxWidth)
                        } else {
                            (cue.size * maxWidth).roundToInt().coerceIn(1, maxWidth)
                        }
                    val layout =
                        StaticLayout.Builder.obtain(
                                styledText,
                                0,
                                styledText.length,
                                paint,
                                layoutWidth,
                            )
                            .setAlignment(cue.textAlignment ?: Layout.Alignment.ALIGN_CENTER)
                            .setIncludePad(true)
                            .build()

                    val left =
                        if (cue.position == Cue.DIMEN_UNSET) {
                            (width - layout.width) / 2f
                        } else {
                            (width * cue.position - anchorOffset(cue.positionAnchor, layout.width))
                                .coerceIn(0f, (width - layout.width).toFloat())
                        }

                    val top =
                        when {
                            cue.line == Cue.DIMEN_UNSET -> {
                                defaultBottom -= layout.height
                                defaultBottom
                            }
                            cue.lineType == Cue.LINE_TYPE_FRACTION ->
                                height * cue.line - anchorOffset(cue.lineAnchor, layout.height)
                            else -> {
                                val lineHeight = layout.getLineBottom(0) - layout.getLineTop(0)
                                if (cue.line >= 0) cue.line * lineHeight
                                else height - layout.height + (cue.line + 1) * lineHeight
                            }
                        }
                    PlacedCue(
                        layout,
                        left,
                        top.coerceIn(0f, (height - layout.height).coerceAtLeast(0).toFloat()),
                    )
                }
                .asReversed()
        invalidate()
    }

    private fun anchorOffset(anchor: Int, size: Int): Float =
        when (anchor) {
            Cue.ANCHOR_TYPE_END -> size.toFloat()
            Cue.ANCHOR_TYPE_MIDDLE -> size / 2f
            else -> 0f
        }

    private fun CharSequence.keepEmphasis(): CharSequence {
        if (this !is Spanned) return this
        val result = SpannableString(toString())
        for (span in getSpans(0, length, CharacterStyle::class.java)) {
            if (span is StyleSpan || span is UnderlineSpan || span is StrikethroughSpan) {
                result.setSpan(span, getSpanStart(span), getSpanEnd(span), getSpanFlags(span))
            }
        }
        return result
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for ((layout, left, top) in layouts) {
            val save = canvas.save()
            canvas.translate(left, top)
            if (Color.alpha(backgroundPaint.color) != 0) {
                val horizontalPadding = paint.textSize / 8
                for (line in 0 until layout.lineCount) {
                    val left = layout.getLineLeft(line)
                    val right = layout.getLineRight(line)
                    if (right <= left) continue
                    canvas.drawRect(
                        left - horizontalPadding,
                        layout.getLineTop(line).toFloat(),
                        right + horizontalPadding,
                        layout.getLineBottom(line).toFloat(),
                        backgroundPaint,
                    )
                }
            }
            if (style.outline) {
                paint.style = Paint.Style.STROKE
                paint.color = style.outlineColor
                layout.draw(canvas)
            }
            paint.style = Paint.Style.FILL
            paint.color = style.textArgb
            layout.draw(canvas)
            canvas.restoreToCount(save)
        }
    }

    companion object {
        private const val TEXT_SIZE_FRACTION = SubtitleView.DEFAULT_TEXT_SIZE_FRACTION

        fun canStyle(cue: Cue): Boolean =
            cue.text != null && cue.verticalType == Cue.TYPE_UNSET && cue.shearDegrees == 0f

        fun applyFallbackStyle(view: SubtitleView, style: SubtitleStyle) {
            view.setStyle(
                CaptionStyleCompat(
                    style.textArgb,
                    style.backgroundArgb,
                    Color.TRANSPARENT,
                    if (style.outline) CaptionStyleCompat.EDGE_TYPE_OUTLINE
                    else CaptionStyleCompat.EDGE_TYPE_NONE,
                    style.outlineColor,
                    Typeface.create(style.font.family, Typeface.NORMAL),
                ),
            )
            view.setFractionalTextSize(TEXT_SIZE_FRACTION * style.size / 100)
            view.setApplyEmbeddedFontSizes(false)
        }
    }
}
