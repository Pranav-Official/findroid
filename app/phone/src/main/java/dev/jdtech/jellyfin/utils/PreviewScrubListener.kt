package dev.jdtech.jellyfin.utils

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.media3.common.Player
import androidx.media3.ui.TimeBar
import coil3.load
import coil3.request.crossfade
import coil3.request.transformations
import coil3.transform.RoundedCornersTransformation
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.Trickplay
import kotlinx.coroutines.Dispatchers
import timber.log.Timber

class PreviewScrubListener(
    private val previewContainer: View,
    private val scrubbingPreview: ImageView,
    private val previewTime: TextView,
    private val previewChapter: TextView,
    private val timeBarView: View,
    private val player: Player,
) : TimeBar.OnScrubListener {
    var currentTrickplay: Trickplay? = null
    var currentChapters: List<PlayerChapter> = emptyList()
    var trickplayEnabled: Boolean = true
    private val roundedCorners = RoundedCornersTransformation(10f)
    private var currentBitMap: Bitmap? = null

    override fun onScrubStart(timeBar: TimeBar, position: Long) {
        Timber.d("Scrubbing started at $position")
        if (player.duration <= 0L) return

        previewContainer.visibility = View.VISIBLE
        onScrubMove(timeBar, position)
    }

    override fun onScrubMove(timeBar: TimeBar, position: Long) {
        Timber.d("Scrubbing to $position")

        try {
            val duration = player.duration
            if (duration <= 0L) {
                previewContainer.visibility = View.GONE
                return
            }

            previewTime.text = formatTimestamp(position)

            val chapterName =
                currentChapters.lastOrNull { it.startPosition <= position }?.name?.takeIf {
                    it.isNotBlank()
                }
            previewChapter.isVisible = chapterName != null
            if (chapterName != null) {
                previewChapter.text = chapterName
            }

            val trickplay = if (trickplayEnabled) currentTrickplay else null
            if (trickplay != null && trickplay.images.isNotEmpty() && trickplay.interval > 0) {
                val index =
                    position.div(trickplay.interval).toInt().coerceIn(0, trickplay.images.lastIndex)
                val image = trickplay.images[index]
                scrubbingPreview.isVisible = true
                if (currentBitMap != image) {
                    scrubbingPreview.load(image) {
                        coroutineContext(Dispatchers.Main.immediate)
                        crossfade(false)
                        transformations(roundedCorners)
                    }
                    currentBitMap = image
                }
            } else {
                scrubbingPreview.isVisible = false
            }

            val parent = previewContainer.parent as ViewGroup
            val offset = (position.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            val width = previewContainer.width
            if (width > 0) {
                val minX = parent.paddingLeft.toFloat()
                val maxX = (parent.width - parent.paddingRight - width).toFloat().coerceAtLeast(minX)
                val centerX = timeBarView.left + (timeBarView.right - timeBarView.left) * offset
                previewContainer.x = (centerX - width / 2f).coerceIn(minX, maxX)
            }
        } catch (e: Exception) {
            previewContainer.visibility = View.GONE
            Timber.e(e)
        }
    }

    override fun onScrubStop(timeBar: TimeBar, position: Long, canceled: Boolean) {
        Timber.d("Scrubbing stopped at $position")
        previewContainer.visibility = View.GONE
    }

    private fun formatTimestamp(ms: Long): String {
        val total = (ms.coerceAtLeast(0L) / 1000L).toInt()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
